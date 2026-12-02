package com.example.autocase.integration;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class JiraClient {

    private final IntegrationProperties properties;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(20))
            .build();

    public boolean isLive() {
        return properties.getJira().isLive();
    }

    /**
     * Fetch a ticket using the best available credentials (user OAuth, user API token, or env).
     */
    public Map<String, Object> fetchTicket(String ticketId, JiraCredentials creds) {
        String key = requireTicketKey(ticketId);
        JiraCredentials resolved = resolveCredentials(creds);

        if (resolved.oauth()) {
            return fetchIssueBearer(
                    "https://api.atlassian.com/ex/jira/" + resolved.cloudId() + "/rest/api/3/issue/"
                            + encode(key) + "?fields=summary,description,status,issuetype",
                    resolved.token(),
                    key,
                    "LIVE_JIRA_OAUTH"
            );
        }

        return fetchIssueBasic(
                trimSlash(resolved.baseUrl()) + "/rest/api/3/issue/"
                        + encode(key) + "?fields=summary,description,status,issuetype",
                resolved.email(),
                resolved.token(),
                key,
                "LIVE_JIRA"
        );
    }

    /** Recent / matching issues for picker UI. Uses /rest/api/3/search/jql (legacy /search is gone — HTTP 410). */
    public List<Map<String, Object>> searchTickets(String query, JiraCredentials creds) {
        JiraCredentials resolved = resolveCredentials(creds);
        String jql;
        if (query != null && !query.isBlank()) {
            String q = query.trim().replace("\"", "\\\"");
            if (q.matches("(?i)^[A-Z][A-Z0-9]+-\\d+$")) {
                jql = "key = " + q.toUpperCase(Locale.ROOT);
            } else {
                jql = "(summary ~ \"" + q + "*\" OR description ~ \"" + q + "*\" OR text ~ \"" + q + "*\") ORDER BY updated DESC";
            }
        } else {
            jql = "assignee = currentUser() OR reporter = currentUser() ORDER BY updated DESC";
        }

        // Atlassian removed GET/POST /rest/api/3/search — migrate to /search/jql (CHANGE-2046).
        String path = "/rest/api/3/search/jql";
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("jql", jql);
        body.put("maxResults", 25);
        body.put("fields", List.of("summary", "status", "issuetype", "updated"));

        HttpResponse<String> response;
        try {
            String json = objectMapper.writeValueAsString(body);
            if (resolved.oauth()) {
                response = sendBearerJson(
                        "https://api.atlassian.com/ex/jira/" + resolved.cloudId() + path,
                        resolved.token(),
                        json
                );
            } else {
                response = sendBasicJson(
                        trimSlash(resolved.baseUrl()) + path,
                        resolved.email(),
                        resolved.token(),
                        json
                );
            }
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalArgumentException("Jira search failed: " + ex.getMessage());
        }

        if (response.statusCode() >= 300) {
            throw new IllegalArgumentException(jiraHttpError("search", response.statusCode(), response.body()));
        }

        try {
            JsonNode root = objectMapper.readTree(response.body());
            JsonNode issues = root.path("issues");
            List<Map<String, Object>> out = new ArrayList<>();
            if (issues.isArray()) {
                for (JsonNode issue : issues) {
                    JsonNode fields = issue.path("fields");
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", issue.path("key").asText(""));
                    row.put("title", fields.path("summary").asText(""));
                    row.put("status", fields.path("status").path("name").asText(""));
                    row.put("issueType", fields.path("issuetype").path("name").asText(""));
                    row.put("updated", fields.path("updated").asText(""));
                    out.add(row);
                }
            }
            return out;
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalArgumentException("Could not parse Jira search response: " + ex.getMessage());
        }
    }

    /** Verify API token / OAuth credentials by calling myself or accessible-resources. */
    public Map<String, Object> verifyConnection(JiraCredentials creds) {
        JiraCredentials resolved = resolveCredentials(creds);
        try {
            if (resolved.oauth()) {
                CloudSite site = resolveCloudSite(resolved.token())
                        .orElseThrow(() -> new IllegalArgumentException(
                                "Jira OAuth token has no accessible sites. Reconnect Jira."));
                return Map.of(
                        "ok", true,
                        "mode", "OAUTH",
                        "cloudId", site.cloudId(),
                        "siteUrl", site.url(),
                        "displayName", site.name()
                );
            }
            String site = normalizeAtlassianSiteUrl(resolved.baseUrl());
            HttpResponse<String> response = sendBasic(
                    site + "/rest/api/3/myself",
                    resolved.email(),
                    resolved.token()
            );
            if (response.statusCode() >= 300) {
                throw new IllegalArgumentException(jiraHttpError("myself", response.statusCode(), response.body()));
            }
            JsonNode me = readJsonBody(response.body(), "connection check");
            return Map.of(
                    "ok", true,
                    "mode", "API_TOKEN",
                    "email", me.path("emailAddress").asText(resolved.email()),
                    "displayName", me.path("displayName").asText(resolved.email()),
                    "siteUrl", site
            );
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalArgumentException("Jira connection check failed: " + ex.getMessage());
        }
    }

    public Optional<CloudSite> resolveCloudSite(String oauthToken) {
        if (oauthToken == null || oauthToken.isBlank()) return Optional.empty();
        try {
            HttpResponse<String> response = sendBearer(
                    "https://api.atlassian.com/oauth/token/accessible-resources",
                    oauthToken
            );
            if (response.statusCode() >= 300) {
                log.warn("Jira accessible-resources HTTP {}", response.statusCode());
                return Optional.empty();
            }
            JsonNode arr = objectMapper.readTree(response.body());
            if (!arr.isArray() || arr.isEmpty()) return Optional.empty();
            JsonNode first = arr.get(0);
            return Optional.of(new CloudSite(
                    first.path("id").asText(""),
                    first.path("url").asText(""),
                    first.path("name").asText("Jira")
            ));
        } catch (Exception ex) {
            log.warn("Jira accessible-resources failed: {}", ex.getMessage());
            return Optional.empty();
        }
    }

    private Map<String, Object> fetchIssueBasic(
            String url, String email, String apiToken, String key, String source
    ) {
        try {
            HttpResponse<String> response = sendBasic(url, email, apiToken);
            if (response.statusCode() == 404) {
                throw new IllegalArgumentException("Jira ticket not found: " + key);
            }
            if (response.statusCode() >= 300) {
                throw new IllegalArgumentException(jiraHttpError("issue " + key, response.statusCode(), response.body()));
            }
            return mapIssue(objectMapper.readTree(response.body()), key, source);
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalArgumentException("Jira fetch failed: " + ex.getMessage());
        }
    }

    private Map<String, Object> fetchIssueBearer(String url, String token, String key, String source) {
        try {
            HttpResponse<String> response = sendBearer(url, token);
            if (response.statusCode() == 404) {
                throw new IllegalArgumentException("Jira ticket not found: " + key);
            }
            if (response.statusCode() >= 300) {
                throw new IllegalArgumentException(jiraHttpError("issue " + key, response.statusCode(), response.body()));
            }
            return mapIssue(objectMapper.readTree(response.body()), key, source);
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalArgumentException("Jira OAuth fetch failed: " + ex.getMessage());
        }
    }

    private HttpResponse<String> sendBasic(String url, String email, String apiToken) throws Exception {
        String basic = Base64.getEncoder().encodeToString(
                (email + ":" + apiToken).getBytes(StandardCharsets.UTF_8));
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(30))
                .header("Authorization", "Basic " + basic)
                .header("Accept", "application/json")
                .GET()
                .build();
        return httpClient.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> sendBasicJson(String url, String email, String apiToken, String jsonBody) throws Exception {
        String basic = Base64.getEncoder().encodeToString(
                (email + ":" + apiToken).getBytes(StandardCharsets.UTF_8));
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(30))
                .header("Authorization", "Basic " + basic)
                .header("Accept", "application/json")
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody != null ? jsonBody : "{}"))
                .build();
        return httpClient.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> sendBearer(String url, String token) throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(30))
                .header("Authorization", "Bearer " + token)
                .header("Accept", "application/json")
                .GET()
                .build();
        return httpClient.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> sendBearerJson(String url, String token, String jsonBody) throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(30))
                .header("Authorization", "Bearer " + token)
                .header("Accept", "application/json")
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody != null ? jsonBody : "{}"))
                .build();
        return httpClient.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private JiraCredentials resolveCredentials(JiraCredentials creds) {
        if (creds != null && creds.oauth()) {
            return creds;
        }
        if (creds != null && creds.basic()) {
            return creds;
        }
        IntegrationProperties.Jira jira = properties.getJira();
        if (jira.isLive()) {
            return JiraCredentials.basic(jira.getBaseUrl(), jira.getEmail(), jira.getApiToken());
        }
        throw new IllegalArgumentException(
                "Jira is not connected. Open Integrations and connect with your site URL, email, and API token "
                        + "(or configure OAuth / AUTOCASE_JIRA_*)."
        );
    }

    private Map<String, Object> mapIssue(JsonNode root, String ticketId, String source) {
        JsonNode fields = root.path("fields");
        Map<String, Object> ticket = new LinkedHashMap<>();
        ticket.put("id", root.path("key").asText(ticketId.toUpperCase(Locale.ROOT)));
        ticket.put("title", fields.path("summary").asText(""));
        ticket.put("description", extractDescription(fields.path("description")));
        ticket.put("status", fields.path("status").path("name").asText(""));
        ticket.put("issueType", fields.path("issuetype").path("name").asText(""));
        ticket.put("acceptanceCriteria", List.of());
        ticket.put("source", source);
        return ticket;
    }

    private String extractDescription(JsonNode descriptionNode) {
        if (descriptionNode == null || descriptionNode.isNull() || descriptionNode.isMissingNode()) {
            return "";
        }
        if (descriptionNode.isTextual()) {
            return descriptionNode.asText();
        }
        StringBuilder sb = new StringBuilder();
        extractText(descriptionNode, sb);
        return sb.toString().trim();
    }

    private void extractText(JsonNode node, StringBuilder sb) {
        if (node == null || node.isNull()) return;
        if (node.isTextual()) {
            if (!sb.isEmpty()) sb.append(' ');
            sb.append(node.asText());
            return;
        }
        if (node.isArray() || node.isObject()) {
            node.forEach(child -> extractText(child, sb));
        }
    }

    private static String requireTicketKey(String ticketId) {
        if (ticketId == null || ticketId.isBlank()) {
            throw new IllegalArgumentException("Enter a Jira ticket ID (e.g. PROJ-123).");
        }
        return ticketId.trim().toUpperCase(Locale.ROOT);
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static String trimSlash(String url) {
        if (url == null) return "";
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    /**
     * Accepts pasted browser URLs like https://x.atlassian.net/jira/cc and keeps only origin.
     */
    public static String normalizeAtlassianSiteUrl(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException(
                    "Enter your Jira site URL, e.g. https://your-company.atlassian.net (no /jira path)."
            );
        }
        String value = raw.trim();
        if (!value.startsWith("http://") && !value.startsWith("https://")) {
            value = "https://" + value;
        }
        try {
            java.net.URI uri = java.net.URI.create(value);
            if (uri.getHost() == null || uri.getHost().isBlank()) {
                throw new IllegalArgumentException("Invalid Jira site URL.");
            }
            String scheme = uri.getScheme() == null ? "https" : uri.getScheme();
            int port = uri.getPort();
            String origin = scheme + "://" + uri.getHost() + (port > 0 ? ":" + port : "");
            return trimSlash(origin);
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalArgumentException(
                    "Invalid Jira site URL. Use https://your-company.atlassian.net only."
            );
        }
    }

    private JsonNode readJsonBody(String body, String action) {
        if (body == null || body.isBlank()) {
            throw new IllegalArgumentException("Jira " + action + " returned an empty response.");
        }
        String trimmed = body.stripLeading();
        if (trimmed.startsWith("<")) {
            throw new IllegalArgumentException(
                    "Jira returned a web page instead of API data. Use only the site root "
                            + "(e.g. https://jay-shri.atlassian.net), not a /jira/... browser path, "
                            + "and confirm the API token belongs to that site."
            );
        }
        try {
            return objectMapper.readTree(body);
        } catch (Exception ex) {
            throw new IllegalArgumentException("Jira " + action + " returned invalid JSON.");
        }
    }

    private static String jiraHttpError(String action, int status, String body) {
        if (body != null && body.stripLeading().startsWith("<")) {
            return "Jira " + action + " returned HTML (HTTP " + status
                    + "). Use site URL like https://your-company.atlassian.net with no extra path.";
        }
        String detail = body == null ? "" : body.replaceAll("\\s+", " ").trim();
        if (detail.length() > 220) detail = detail.substring(0, 220) + "…";
        if (status == 401 || status == 403) {
            return "Jira " + action + " unauthorized (HTTP " + status + "). Check site URL, email, and API token.";
        }
        return "Jira " + action + " failed (HTTP " + status + ")" + (detail.isBlank() ? "" : ": " + detail);
    }

    public record CloudSite(String cloudId, String url, String name) {}

    public record JiraCredentials(String baseUrl, String email, String token, String cloudId) {
        public static JiraCredentials oauth(String token, String cloudId) {
            return new JiraCredentials(null, null, token, cloudId);
        }

        public static JiraCredentials basic(String baseUrl, String email, String apiToken) {
            return new JiraCredentials(normalizeAtlassianSiteUrl(baseUrl), email, apiToken, null);
        }

        public boolean oauth() {
            return token != null && !token.isBlank() && cloudId != null && !cloudId.isBlank();
        }

        public boolean basic() {
            return token != null && !token.isBlank()
                    && email != null && !email.isBlank()
                    && baseUrl != null && !baseUrl.isBlank();
        }
    }
}
