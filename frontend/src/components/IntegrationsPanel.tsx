import React, { useEffect, useState } from 'react';
import { BackToHome } from './BackToHome';

interface Integration {
  id: string;
  provider: string;
  status: string;
  siteUrl?: string;
  displayName?: string;
  demoAccount?: string;
  mode?: string;
  live?: boolean;
  oauthLoginUrl?: string;
  updatedAt?: string;
}

interface ProviderCap {
  live: boolean;
  mode: string;
  oauthLive?: boolean;
  loginUrl?: string;
}

interface CapabilityStatus {
  jira: ProviderCap;
  gitlab: ProviderCap;
  github?: ProviderCap;
  ai: { live: boolean; mode: string };
  email: { live: boolean; mode: string };
  sso: { live: boolean; mode: string; providerName?: string; loginUrl?: string };
  runner: { enabled: boolean; externalCommand: boolean };
}

interface RepoRow {
  id: string;
  name: string;
  fullName?: string;
  url?: string;
  htmlUrl?: string;
  defaultBranch?: string;
  source?: string;
}

interface IntegrationsPanelProps {
  providerFilter?: 'JIRA' | 'GITLAB' | 'GITHUB' | 'ALL';
  onBackHome?: () => void;
}

async function apiJson<T>(url: string, init?: RequestInit) {
  const res = await fetch(url, { credentials: 'include', ...init });
  const json = await res.json().catch(() => null);
  return { ok: res.ok && json?.success, data: json?.data as T, message: json?.message as string };
}

const FALLBACK_LOGIN: Record<string, string> = {
  GITHUB: 'https://github.com/login',
  GITLAB: 'https://gitlab.com/users/sign_in',
  JIRA: 'https://id.atlassian.com/login',
};

export const IntegrationsPanel: React.FC<IntegrationsPanelProps> = ({
  providerFilter = 'ALL',
  onBackHome,
}) => {
  const [items, setItems] = useState<Integration[]>([]);
  const [caps, setCaps] = useState<CapabilityStatus | null>(null);
  const [message, setMessage] = useState<string | null>(null);
  const [busy, setBusy] = useState<string | null>(null);
  const [githubRepos, setGithubRepos] = useState<RepoRow[]>([]);
  const [gitlabRepos, setGitlabRepos] = useState<RepoRow[]>([]);
  const [reposMessage, setReposMessage] = useState<string | null>(null);

  const [jiraFormOpen, setJiraFormOpen] = useState(false);
  const [jiraSiteUrl, setJiraSiteUrl] = useState('');
  const [jiraEmail, setJiraEmail] = useState('');
  const [jiraApiToken, setJiraApiToken] = useState('');

  const [githubFormOpen, setGithubFormOpen] = useState(false);
  const [githubToken, setGithubToken] = useState('');

  const [gitlabFormOpen, setGitlabFormOpen] = useState(false);
  const [gitlabSiteUrl, setGitlabSiteUrl] = useState('https://gitlab.com');
  const [gitlabToken, setGitlabToken] = useState('');

  const loadRepos = async (itemsList: Integration[]) => {
    const gh = itemsList.find((i) => i.provider === 'GITHUB' && i.status === 'CONNECTED');
    const gl = itemsList.find((i) => i.provider === 'GITLAB' && i.status === 'CONNECTED');
    if (gh) {
      const res = await apiJson<RepoRow[]>('/api/integrations/github/my-repos');
      setGithubRepos(res.data || []);
      if (res.message) setReposMessage(res.message);
    } else {
      setGithubRepos([]);
    }
    if (gl) {
      const res = await apiJson<RepoRow[]>('/api/integrations/gitlab/my-repos');
      setGitlabRepos(res.data || []);
      if (res.message) setReposMessage(res.message);
    } else {
      setGitlabRepos([]);
    }
  };

  const load = async () => {
    const [listRes, statusRes] = await Promise.all([
      apiJson<Integration[]>('/api/integrations'),
      apiJson<CapabilityStatus>('/api/integrations/status'),
    ]);
    if (listRes.ok && listRes.data) {
      setItems(listRes.data);
      await loadRepos(listRes.data);
    }
    if (statusRes.ok && statusRes.data) setCaps(statusRes.data);
  };

  useEffect(() => {
    load();
    const params = new URLSearchParams(window.location.search);
    const connected =
      params.get('github') === 'connected'
        ? 'GitHub'
        : params.get('gitlab') === 'connected'
          ? 'GitLab'
          : params.get('jira') === 'connected'
            ? 'Jira'
            : null;
    if (connected) {
      setMessage(`${connected} connected — loading your credentials and repositories…`);
      window.history.replaceState({}, '', window.location.pathname);
    }
    if (params.get('oauth') === 'error') {
      setMessage('Provider login failed. Use a personal access token below, or ask an admin to enable OAuth.');
    }
  }, []);

  const loginUrlFor = (provider: string, item?: Integration) => {
    if (item?.oauthLoginUrl) return item.oauthLoginUrl;
    const key = provider.toUpperCase();
    if (key === 'GITHUB' && caps?.github?.loginUrl) return caps.github.loginUrl;
    if (key === 'GITLAB' && caps?.gitlab?.loginUrl) return caps.gitlab.loginUrl;
    if (key === 'JIRA' && caps?.jira?.loginUrl) return caps.jira.loginUrl;
    return FALLBACK_LOGIN[key] || '';
  };

  const connectOauth = async (provider: string) => {
    setBusy(provider);
    setMessage(null);

    const known = loginUrlFor(provider, items.find((i) => i.provider === provider));
    if (known && known.includes('/oauth2/authorization/')) {
      const res = await apiJson<Integration>(`/api/integrations/${provider}/connect`, { method: 'POST' });
      const url = res.data?.oauthLoginUrl || known;
      if (url.includes('/oauth2/authorization/')) {
        window.location.href = url;
        return;
      }
    }

    setBusy(null);
    setMessage(
      `${provider} OAuth is not enabled on this server. Use Connect with personal access token below.`
    );
  };

  const disconnect = async (provider: string) => {
    setBusy(provider);
    const res = await apiJson<Integration>(`/api/integrations/${provider}/disconnect`, { method: 'POST' });
    setBusy(null);
    setMessage(res.message || (res.ok ? 'Disconnected' : 'Failed'));
    await load();
  };

  const visible = items.filter((i) =>
    providerFilter === 'ALL' ? true : i.provider === providerFilter
  );

  const connectJiraToken = async () => {
    setBusy('JIRA');
    setMessage(null);
    const res = await apiJson<Integration>('/api/integrations/jira/connect-token', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        siteUrl: jiraSiteUrl.trim(),
        email: jiraEmail.trim(),
        apiToken: jiraApiToken.trim(),
      }),
    });
    setBusy(null);
    if (!res.ok) {
      setMessage(res.message || 'Could not connect Jira');
      return;
    }
    setMessage(res.message || 'Jira connected');
    setJiraApiToken('');
    setJiraFormOpen(false);
    await load();
  };

  const connectGithubToken = async () => {
    setBusy('GITHUB');
    setMessage(null);
    const res = await apiJson<Integration>('/api/integrations/github/connect-token', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ apiToken: githubToken.trim() }),
    });
    setBusy(null);
    if (!res.ok) {
      setMessage(res.message || 'Could not connect GitHub');
      return;
    }
    setMessage(res.message || 'GitHub connected');
    setGithubToken('');
    setGithubFormOpen(false);
    await load();
  };

  const connectGitlabToken = async () => {
    setBusy('GITLAB');
    setMessage(null);
    const res = await apiJson<Integration>('/api/integrations/gitlab/connect-token', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        siteUrl: gitlabSiteUrl.trim() || 'https://gitlab.com',
        apiToken: gitlabToken.trim(),
      }),
    });
    setBusy(null);
    if (!res.ok) {
      setMessage(res.message || 'Could not connect GitLab');
      return;
    }
    setMessage(res.message || 'GitLab connected');
    setGitlabToken('');
    setGitlabFormOpen(false);
    await load();
  };

  const showGithubRepos =
    providerFilter === 'ALL' || providerFilter === 'GITHUB' ? githubRepos : [];
  const showGitlabRepos =
    providerFilter === 'ALL' || providerFilter === 'GITLAB' ? gitlabRepos : [];

  const oauthLive = (provider: string) => {
    if (provider === 'GITHUB') return Boolean(caps?.github?.oauthLive);
    if (provider === 'GITLAB') return Boolean(caps?.gitlab?.oauthLive);
    if (provider === 'JIRA') return Boolean(caps?.jira?.oauthLive);
    return false;
  };

  return (
    <div className="tab-placeholder-view">
      {onBackHome && <BackToHome onBack={onBackHome} />}
      <h2>
        {providerFilter === 'ALL'
          ? 'Connected Integrations'
          : providerFilter === 'JIRA'
            ? 'Jira Integration'
            : providerFilter === 'GITHUB'
              ? 'GitHub Integration'
              : 'GitLab Integration'}
      </h2>
      <p>
        Connect with a personal access token (recommended). OAuth sign-in is optional when your admin
        has configured it.
      </p>

      {caps && (
        <div className="projects-grid-view" style={{ marginBottom: 16 }}>
          {(
            [
              ['Jira', caps.jira.oauthLive || caps.jira.live],
              ['GitLab', caps.gitlab.oauthLive || caps.gitlab.live],
              ['GitHub', caps.github?.oauthLive || caps.github?.live || false],
            ] as [string, boolean][]
          ).map(([label, live]) => (
            <div key={label} className="placeholder-card">
              <span className={`status-chip ${live ? 'ok' : 'warn'}`}>
                {live ? 'Available' : 'Connect below'}
              </span>
              <h3>{label}</h3>
              <p>
                {live
                  ? 'Ready to connect with your account'
                  : 'Use a personal access token to connect'}
              </p>
            </div>
          ))}
        </div>
      )}

      {message && <p className="projects-banner-ok">{message}</p>}
      {reposMessage && <p className="text-muted">{reposMessage}</p>}

      <div className="projects-grid-view">
        {visible.map((i) => (
          <div key={i.id} className="placeholder-card">
            <span className={`badge-status-completed ${i.status === 'CONNECTED' ? '' : 'warn'}`}>
              {i.status === 'CONNECTED' ? 'Connected' : 'Not connected'}
            </span>
            <h3>{i.displayName || i.provider}</h3>
            <p>{i.siteUrl || 'Connect to link your account'}</p>
            {i.demoAccount && <p className="text-muted">Account: {i.demoAccount}</p>}
            <p className="text-muted">Mode: {i.mode || '—'}</p>
            <div style={{ display: 'flex', gap: 8, marginTop: 12, flexWrap: 'wrap' }}>
              {i.provider === 'JIRA' && (
                <button
                  className="btn-github-cta"
                  type="button"
                  disabled={busy === i.provider}
                  onClick={() => setJiraFormOpen((v) => !v)}
                >
                  {i.status === 'CONNECTED' ? 'Update Jira API token' : 'Connect with API token'}
                </button>
              )}
              {i.provider === 'GITHUB' && (
                <button
                  className="btn-github-cta"
                  type="button"
                  disabled={busy === i.provider}
                  onClick={() => setGithubFormOpen((v) => !v)}
                >
                  {i.status === 'CONNECTED' ? 'Update GitHub token' : 'Connect with personal access token'}
                </button>
              )}
              {i.provider === 'GITLAB' && (
                <button
                  className="btn-github-cta"
                  type="button"
                  disabled={busy === i.provider}
                  onClick={() => setGitlabFormOpen((v) => !v)}
                >
                  {i.status === 'CONNECTED' ? 'Update GitLab token' : 'Connect with personal access token'}
                </button>
              )}

              {i.status === 'CONNECTED' && (
                <button
                  className="btn-secondary-sm"
                  disabled={busy === i.provider}
                  onClick={() => disconnect(i.provider)}
                >
                  Disconnect
                </button>
              )}

              {oauthLive(i.provider) && (
                <button
                  className="btn-secondary-sm"
                  disabled={busy === i.provider}
                  onClick={() => void connectOauth(i.provider)}
                >
                  {busy === i.provider ? 'Opening…' : `Sign in with ${i.provider === 'GITHUB' ? 'GitHub' : i.provider === 'GITLAB' ? 'GitLab' : 'Jira'}`}
                </button>
              )}
            </div>

            {i.provider === 'JIRA' && jiraFormOpen && (
              <div className="jira-token-form" style={{ marginTop: 14 }}>
                <div className="form-group">
                  <label>Jira site URL</label>
                  <input
                    className="form-input font-mono"
                    value={jiraSiteUrl}
                    onChange={(e) => setJiraSiteUrl(e.target.value)}
                    placeholder="https://your-domain.atlassian.net"
                  />
                  <p className="text-muted" style={{ fontSize: '0.75rem', marginTop: 6 }}>
                    Use only the site root (e.g. https://jay-shri.atlassian.net) — not /jira/cc or /browse/….
                  </p>
                </div>
                <div className="form-group">
                  <label>Atlassian email</label>
                  <input
                    className="form-input"
                    type="email"
                    value={jiraEmail}
                    onChange={(e) => setJiraEmail(e.target.value)}
                    placeholder="you@company.com"
                  />
                </div>
                <div className="form-group">
                  <label>API token</label>
                  <input
                    className="form-input font-mono"
                    type="password"
                    value={jiraApiToken}
                    onChange={(e) => setJiraApiToken(e.target.value)}
                    placeholder="Paste API token"
                  />
                  <p className="text-muted" style={{ fontSize: '0.75rem', marginTop: 6 }}>
                    Create at id.atlassian.com → Security → API tokens
                  </p>
                </div>
                <button
                  type="button"
                  className="btn-primary-sm"
                  disabled={busy === 'JIRA' || !jiraSiteUrl.trim() || !jiraEmail.trim() || !jiraApiToken.trim()}
                  onClick={() => void connectJiraToken()}
                >
                  {busy === 'JIRA' ? 'Connecting…' : 'Save & verify'}
                </button>
              </div>
            )}

            {i.provider === 'GITHUB' && githubFormOpen && (
              <div className="jira-token-form" style={{ marginTop: 14 }}>
                <div className="form-group">
                  <label>GitHub personal access token</label>
                  <input
                    className="form-input font-mono"
                    type="password"
                    value={githubToken}
                    onChange={(e) => setGithubToken(e.target.value)}
                    placeholder="ghp_… or github_pat_…"
                  />
                  <p className="text-muted" style={{ fontSize: '0.75rem', marginTop: 6 }}>
                    Create at github.com/settings/tokens — classic token needs <strong>repo</strong> scope
                    (or fine-grained: Contents + Metadata on your repos).
                  </p>
                </div>
                <button
                  type="button"
                  className="btn-primary-sm"
                  disabled={busy === 'GITHUB' || !githubToken.trim()}
                  onClick={() => void connectGithubToken()}
                >
                  {busy === 'GITHUB' ? 'Connecting…' : 'Save & verify'}
                </button>
              </div>
            )}

            {i.provider === 'GITLAB' && gitlabFormOpen && (
              <div className="jira-token-form" style={{ marginTop: 14 }}>
                <div className="form-group">
                  <label>GitLab site URL</label>
                  <input
                    className="form-input font-mono"
                    value={gitlabSiteUrl}
                    onChange={(e) => setGitlabSiteUrl(e.target.value)}
                    placeholder="https://gitlab.com"
                  />
                  <p className="text-muted" style={{ fontSize: '0.75rem', marginTop: 6 }}>
                    Use https://gitlab.com or your self-hosted origin only (no project path).
                  </p>
                </div>
                <div className="form-group">
                  <label>GitLab personal access token</label>
                  <input
                    className="form-input font-mono"
                    type="password"
                    value={gitlabToken}
                    onChange={(e) => setGitlabToken(e.target.value)}
                    placeholder="glpat-…"
                  />
                  <p className="text-muted" style={{ fontSize: '0.75rem', marginTop: 6 }}>
                    Create at GitLab → Preferences → Access Tokens — scopes:{' '}
                    <strong>api</strong> or <strong>read_api</strong> (and write for delivery).
                  </p>
                </div>
                <button
                  type="button"
                  className="btn-primary-sm"
                  disabled={busy === 'GITLAB' || !gitlabToken.trim()}
                  onClick={() => void connectGitlabToken()}
                >
                  {busy === 'GITLAB' ? 'Connecting…' : 'Save & verify'}
                </button>
              </div>
            )}
          </div>
        ))}
      </div>

      {showGithubRepos.length > 0 && (
        <section style={{ marginTop: 28 }}>
          <h3>Your GitHub repositories ({showGithubRepos.length})</h3>
          <div className="admin-table">
            {showGithubRepos.slice(0, 40).map((r) => (
              <div key={r.id} className="admin-row">
                <div>
                  <strong>{r.fullName || r.name}</strong>
                  <div className="text-muted">{r.htmlUrl || r.url}</div>
                </div>
                <span className="status-chip ok">{r.defaultBranch || 'main'}</span>
              </div>
            ))}
          </div>
        </section>
      )}

      {showGitlabRepos.length > 0 && (
        <section style={{ marginTop: 28 }}>
          <h3>Your GitLab projects ({showGitlabRepos.length})</h3>
          <div className="admin-table">
            {showGitlabRepos.slice(0, 40).map((r) => (
              <div key={r.id} className="admin-row">
                <div>
                  <strong>{r.fullName || r.name}</strong>
                  <div className="text-muted">{r.htmlUrl || r.url}</div>
                </div>
                <span className="status-chip ok">{r.defaultBranch || 'main'}</span>
              </div>
            ))}
          </div>
        </section>
      )}
    </div>
  );
};
