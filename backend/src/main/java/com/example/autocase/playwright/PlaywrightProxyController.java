package com.example.autocase.playwright;

import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Proxies a target page into AutoCase so the injected recorder can capture clicks/fills
 * and postMessage them to the parent Playwright Recorder UI (same-origin).
 */
@Slf4j
@RestController
@RequestMapping("/api/playwright")
public class PlaywrightProxyController {

    private static final Pattern ATTR = Pattern.compile(
            "(?i)(\\s(?:href|src|action)=)([\"'])([^\"']+)([\"'])"
    );

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    @GetMapping(value = "/recorder.js", produces = "application/javascript")
    public ResponseEntity<String> recorderScript() {
        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(RECORDER_JS);
    }

    @GetMapping("/proxy")
    public ResponseEntity<byte[]> proxy(
            @RequestParam("url") String rawUrl,
            HttpServletRequest request
    ) {
        try {
            String target = normalizeUrl(rawUrl);
            if (target == null) {
                return ResponseEntity.badRequest()
                        .body("Invalid url".getBytes(StandardCharsets.UTF_8));
            }

            HttpRequest.Builder req = HttpRequest.newBuilder()
                    .uri(URI.create(target))
                    .timeout(Duration.ofSeconds(30))
                    .header("User-Agent", "AutoCaseRecorder/1.0")
                    .GET();

            HttpResponse<byte[]> response = httpClient.send(req.build(), HttpResponse.BodyHandlers.ofByteArray());
            String contentType = response.headers()
                    .firstValue("content-type")
                    .orElse("application/octet-stream");

            byte[] body = response.body() == null ? new byte[0] : response.body();

            if (contentType.toLowerCase(Locale.ROOT).contains("text/html")) {
                String html = new String(body, charsetFrom(contentType));
                String base = baseOf(target);
                String rewritten = rewriteHtml(html, base, request);
                return ResponseEntity.status(response.statusCode())
                        .header(HttpHeaders.CONTENT_TYPE, "text/html; charset=UTF-8")
                        .header("X-Frame-Options", "SAMEORIGIN")
                        .header(HttpHeaders.CACHE_CONTROL, "no-store")
                        .body(rewritten.getBytes(StandardCharsets.UTF_8));
            }

            return ResponseEntity.status(response.statusCode())
                    .header(HttpHeaders.CONTENT_TYPE, contentType)
                    .header(HttpHeaders.CACHE_CONTROL, "no-store")
                    .body(body);
        } catch (Exception ex) {
            log.warn("Proxy failed for {}: {}", rawUrl, ex.getMessage());
            String err = "<html><body style='font-family:sans-serif;padding:24px'>"
                    + "<h3>Could not load page for recording</h3>"
                    + "<p>" + escapeHtml(ex.getMessage()) + "</p>"
                    + "<p>Some sites block embedding/proxying. Try another URL or paste codegen.</p>"
                    + "</body></html>";
            return ResponseEntity.status(502)
                    .header(HttpHeaders.CONTENT_TYPE, "text/html; charset=UTF-8")
                    .body(err.getBytes(StandardCharsets.UTF_8));
        }
    }

    private String rewriteHtml(String html, String baseUrl, HttpServletRequest request) {
        String proxyPrefix = request.getContextPath() + "/api/playwright/proxy?url=";
        Matcher m = ATTR.matcher(html);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String attr = m.group(1);
            String q = m.group(2);
            String value = m.group(3);
            String end = m.group(4);
            String absolute = resolve(baseUrl, value);
            String replacement = attr + q + value + end;
            if (absolute != null && (absolute.startsWith("http://") || absolute.startsWith("https://"))) {
                replacement = attr + q + proxyPrefix + urlEncode(absolute) + end;
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(replacement));
        }
        m.appendTail(sb);

        String inject = "<script src=\"" + request.getContextPath()
                + "/api/playwright/recorder.js\"></script></head>";
        String out = sb.toString();
        if (out.toLowerCase(Locale.ROOT).contains("</head>")) {
            out = out.replaceFirst("(?i)</head>", Matcher.quoteReplacement(inject));
        } else {
            out = inject.replace("</head>", "") + out;
        }
        // Soften frame blockers for recording iframe
        out = out.replaceAll("(?i)<meta[^>]+http-equiv=[\"']?X-Frame-Options[\"']?[^>]*>", "");
        return out;
    }

    private static String normalizeUrl(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String u = raw.trim();
        try {
            u = URLDecoder.decode(u, StandardCharsets.UTF_8);
        } catch (Exception ignored) {
            // keep raw
        }
        if (!u.startsWith("http://") && !u.startsWith("https://")) {
            u = "https://" + u;
        }
        try {
            URI uri = URI.create(u);
            if (uri.getHost() == null) return null;
            String host = uri.getHost().toLowerCase(Locale.ROOT);
            if (host.equals("localhost") || host.equals("127.0.0.1") || host.endsWith(".local")) {
                // allow local apps under test
            }
            return uri.toString();
        } catch (Exception ex) {
            return null;
        }
    }

    private static String baseOf(String url) {
        try {
            URI uri = URI.create(url);
            String path = uri.getPath();
            if (path == null || path.isBlank() || path.equals("/")) {
                return uri.getScheme() + "://" + uri.getAuthority() + "/";
            }
            int slash = path.lastIndexOf('/');
            String dir = slash >= 0 ? path.substring(0, slash + 1) : "/";
            return uri.getScheme() + "://" + uri.getAuthority() + dir;
        } catch (Exception ex) {
            return url;
        }
    }

    private static String resolve(String base, String ref) {
        if (ref == null || ref.isBlank()) return null;
        String r = ref.trim();
        if (r.startsWith("#") || r.startsWith("javascript:") || r.startsWith("mailto:") || r.startsWith("data:")) {
            return null;
        }
        try {
            return URI.create(base).resolve(r).toString();
        } catch (Exception ex) {
            return null;
        }
    }

    private static String urlEncode(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    private static String escapeHtml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static java.nio.charset.Charset charsetFrom(String contentType) {
        Optional<String> cs = Optional.ofNullable(contentType)
                .filter(c -> c.toLowerCase(Locale.ROOT).contains("charset="))
                .map(c -> c.substring(c.toLowerCase(Locale.ROOT).indexOf("charset=") + 8).trim());
        try {
            return cs.map(java.nio.charset.Charset::forName).orElse(StandardCharsets.UTF_8);
        } catch (Exception ex) {
            return StandardCharsets.UTF_8;
        }
    }

    private static final String RECORDER_JS = """
            (function () {
              if (window.__autocaseRecorderInstalled) return;
              window.__autocaseRecorderInstalled = true;

              function cssPath(el) {
                if (!el || el.nodeType !== 1) return '';
                if (el.id) return '#' + CSS.escape(el.id);
                var testId = el.getAttribute('data-testid') || el.getAttribute('data-test-id');
                if (testId) return '[data-testid="' + testId.replace(/"/g, '\\\\"') + '"]';
                var parts = [];
                var cur = el;
                var depth = 0;
                while (cur && cur.nodeType === 1 && depth < 5 && cur !== document.body) {
                  var part = cur.tagName.toLowerCase();
                  if (cur.classList && cur.classList.length) {
                    part += '.' + Array.from(cur.classList).slice(0, 2).map(function (c) {
                      return CSS.escape(c);
                    }).join('.');
                  } else {
                    var parent = cur.parentElement;
                    if (parent) {
                      var siblings = Array.from(parent.children).filter(function (x) {
                        return x.tagName === cur.tagName;
                      });
                      if (siblings.length > 1) {
                        part += ':nth-of-type(' + (siblings.indexOf(cur) + 1) + ')';
                      }
                    }
                  }
                  parts.unshift(part);
                  cur = cur.parentElement;
                  depth++;
                }
                return parts.join(' > ');
              }

              function describe(el) {
                if (!el || el.nodeType !== 1) return null;
                var testId = el.getAttribute('data-testid') || el.getAttribute('data-test-id');
                var role = el.getAttribute('role') || '';
                var name = (el.getAttribute('aria-label')
                  || el.innerText
                  || el.getAttribute('placeholder')
                  || el.getAttribute('name')
                  || el.id
                  || el.tagName
                  || 'element').toString().trim().slice(0, 60);
                var tag = el.tagName.toLowerCase();
                var type = (el.getAttribute('type') || '').toLowerCase();

                if (testId) {
                  return { selectorType: 'testid', selector: testId, name: name || testId };
                }
                if (role || tag === 'button' || (tag === 'a' && el.href) || tag === 'input' || tag === 'select' || tag === 'textarea') {
                  var r = role || (tag === 'a' ? 'link' : tag === 'input' ? (type === 'checkbox' || type === 'radio' ? type : 'textbox') : tag);
                  if (tag === 'button' || type === 'submit' || type === 'button') r = 'button';
                  return { selectorType: 'role', selector: r, name: name || r };
                }
                var label = '';
                if (el.id) {
                  var lab = document.querySelector('label[for="' + CSS.escape(el.id) + '"]');
                  if (lab) label = (lab.innerText || '').trim();
                }
                if (label) {
                  return { selectorType: 'label', selector: label, name: label };
                }
                if (el.getAttribute('placeholder')) {
                  return { selectorType: 'placeholder', selector: el.getAttribute('placeholder'), name: el.getAttribute('placeholder') };
                }
                return { selectorType: 'css', selector: cssPath(el), name: name || 'element' };
              }

              function emit(action, el, value) {
                var info = describe(el);
                if (!info || !info.selector) return;
                var payload = {
                  source: 'autocase-recorder',
                  action: action,
                  selectorType: info.selectorType,
                  selector: info.selector,
                  name: info.name,
                  value: value || '',
                  href: location.href
                };
                try { window.parent.postMessage(payload, '*'); } catch (e) {}
              }

              document.addEventListener('click', function (e) {
                var el = e.target;
                if (!el || !el.closest) return;
                var interactive = el.closest('button, a, input, select, textarea, [role="button"], [onclick], label');
                emit('click', interactive || el, '');
              }, true);

              document.addEventListener('change', function (e) {
                var el = e.target;
                if (!el) return;
                var tag = el.tagName.toLowerCase();
                if (tag === 'select') {
                  emit('select', el, el.value || '');
                } else if (tag === 'input' && (el.type === 'checkbox' || el.type === 'radio')) {
                  emit('check', el, el.checked ? 'true' : 'false');
                } else if (tag === 'input' || tag === 'textarea') {
                  emit('fill', el, el.value || '');
                }
              }, true);

              var fillTimer = null;
              var fillEl = null;
              document.addEventListener('input', function (e) {
                var el = e.target;
                if (!el || (el.tagName.toLowerCase() !== 'input' && el.tagName.toLowerCase() !== 'textarea')) return;
                fillEl = el;
                clearTimeout(fillTimer);
                fillTimer = setTimeout(function () {
                  emit('fill', fillEl, fillEl.value || '');
                }, 450);
              }, true);

              // banner so user knows recording is active
              var bar = document.createElement('div');
              bar.textContent = 'AutoCase recording — clicks and fills are captured in the parent panel';
              bar.setAttribute('style',
                'position:fixed;z-index:2147483647;left:0;right:0;bottom:0;padding:8px 12px;'
                + 'background:#0d9488;color:#fff;font:600 12px/1.4 system-ui,sans-serif;'
                + 'box-shadow:0 -2px 10px rgba(0,0,0,.2);pointer-events:none;');
              document.documentElement.appendChild(bar);
            })();
            """;
}
