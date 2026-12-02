import React, { useEffect, useMemo, useState } from 'react';
import type { ProjectItem } from '../types';
import { PaginationBar, paginateSlice } from './PaginationBar';
import { BackToHome } from './BackToHome';

const PROJECTS_PAGE_SIZE = 6;

interface GithubRepo {
  id: string;
  name: string;
  fullName?: string;
  url: string;
  htmlUrl?: string;
  defaultBranch?: string;
  private?: string;
  description?: string;
  source?: string;
}

interface ProjectsPanelProps {
  projects: ProjectItem[];
  onRefresh: () => void;
  onCreateAutomation: () => void;
  onBackHome?: () => void;
  /** Open the GitHub picker immediately (e.g. after OAuth redirect). */
  preferGithubImport?: boolean;
}

export const ProjectsPanel: React.FC<ProjectsPanelProps> = ({
  projects,
  onRefresh,
  onCreateAutomation,
  onBackHome,
  preferGithubImport = false,
}) => {
  const [showForm, setShowForm] = useState(false);
  const [pickerOpen, setPickerOpen] = useState(preferGithubImport);
  const [name, setName] = useState('');
  const [projectKey, setProjectKey] = useState('');
  const [description, setDescription] = useState('');
  const [framework, setFramework] = useState('Java + Selenium + Cucumber + POM');
  const [sourceRepoUrl, setSourceRepoUrl] = useState('https://github.com/org/app.git');
  const [automationRepoUrl, setAutomationRepoUrl] = useState('https://github.com/org/app-automation.git');
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [statusMsg, setStatusMsg] = useState<string | null>(null);
  const [page, setPage] = useState(1);

  const [githubRepos, setGithubRepos] = useState<GithubRepo[]>([]);
  const [selectedRepos, setSelectedRepos] = useState<Set<string>>(new Set());
  const [githubLoginUrl, setGithubLoginUrl] = useState('');
  const [githubOauthLive, setGithubOauthLive] = useState(false);
  const [connectedAccount, setConnectedAccount] = useState<string | null>(null);
  const [reposMessage, setReposMessage] = useState<string | null>(null);
  const [repoQuery, setRepoQuery] = useState('');
  const [loadingRepos, setLoadingRepos] = useState(false);
  /** Per-repo branch + folder chosen after selection. */
  const [repoConfig, setRepoConfig] = useState<
    Record<string, { branch: string; folder: string; branches?: string[] }>
  >({});
  const [sourceBranch, setSourceBranch] = useState('main');
  const [defaultBranch, setDefaultBranch] = useState('main');
  const [automationFolder, setAutomationFolder] = useState('src/test');

  useEffect(() => {
    setPage(1);
  }, [projects.length]);

  useEffect(() => {
    if (preferGithubImport) setPickerOpen(true);
  }, [preferGithubImport]);

  useEffect(() => {
    (async () => {
      try {
        const statusRes = await fetch('/api/public/status');
        const statusJson = await statusRes.json();
        if (statusJson?.success && statusJson.data) {
          setGithubOauthLive(Boolean(statusJson.data.githubOauthLive));
          setGithubLoginUrl(String(statusJson.data.githubLoginUrl || ''));
        }
      } catch {
        // ignore
      }
      try {
        const intRes = await fetch('/api/integrations', { credentials: 'include' });
        const intJson = await intRes.json();
        if (intJson?.success && Array.isArray(intJson.data)) {
          const gh = intJson.data.find(
            (i: { provider?: string; status?: string; demoAccount?: string }) =>
              i.provider === 'GITHUB' && i.status === 'CONNECTED'
          );
          setConnectedAccount(gh?.demoAccount || (gh ? 'GitHub' : null));
        }
      } catch {
        // ignore
      }
    })();
  }, []);

  useEffect(() => {
    if (pickerOpen) loadGithubRepos();
  }, [pickerOpen]);

  const filteredRepos = useMemo(() => {
    const q = repoQuery.trim().toLowerCase();
    if (!q) return githubRepos;
    return githubRepos.filter(
      (r) =>
        (r.fullName || r.name).toLowerCase().includes(q) ||
        (r.description || '').toLowerCase().includes(q)
    );
  }, [githubRepos, repoQuery]);

  const pagedProjects = paginateSlice(projects, page, PROJECTS_PAGE_SIZE);
  const selectedCount = selectedRepos.size;
  const allFilteredSelected =
    filteredRepos.length > 0 && filteredRepos.every((r) => selectedRepos.has(r.id));

  const loadGithubRepos = async () => {
    setLoadingRepos(true);
    setReposMessage(null);
    setError(null);
    try {
      const res = await fetch('/api/integrations/github/my-repos', { credentials: 'include' });
      const json = await res.json();
      if (!res.ok || !json.success) {
        setReposMessage(json.message || 'Could not load GitHub repositories');
        setGithubRepos([]);
        return;
      }
      setGithubRepos(json.data || []);
      setReposMessage(json.message || null);
    } catch {
      setReposMessage('Network error loading GitHub repositories');
    } finally {
      setLoadingRepos(false);
    }
  };

  const ensureRepoConfig = (repo: GithubRepo) => {
    setRepoConfig((prev) => {
      if (prev[repo.id]) return prev;
      return {
        ...prev,
        [repo.id]: {
          branch: repo.defaultBranch || 'main',
          folder: 'src/test',
          branches: [repo.defaultBranch || 'main'],
        },
      };
    });
  };

  const loadBranches = async (repo: GithubRepo) => {
    const fullName = repo.fullName || repo.name;
    if (!fullName) return;
    try {
      const res = await fetch(
        `/api/integrations/github/branches?fullName=${encodeURIComponent(fullName)}`,
        { credentials: 'include' }
      );
      const json = await res.json();
      if (!res.ok || !json.success) return;
      const names = (json.data || [])
        .map((b: { name?: string }) => b.name)
        .filter((n: string | undefined): n is string => Boolean(n));
      if (names.length === 0) return;
      setRepoConfig((prev) => {
        const current = prev[repo.id] || {
          branch: repo.defaultBranch || names[0] || 'main',
          folder: 'src/test',
        };
        const branch = names.includes(current.branch) ? current.branch : names[0];
        return { ...prev, [repo.id]: { ...current, branch, branches: names } };
      });
    } catch {
      // keep defaults
    }
  };

  const toggleRepo = (id: string) => {
    const repo = githubRepos.find((r) => r.id === id);
    setSelectedRepos((prev) => {
      const next = new Set(prev);
      if (next.has(id)) {
        next.delete(id);
      } else {
        next.add(id);
        if (repo) {
          ensureRepoConfig(repo);
          void loadBranches(repo);
        }
      }
      return next;
    });
  };

  const toggleSelectAllFiltered = () => {
    setSelectedRepos((prev) => {
      const next = new Set(prev);
      if (allFilteredSelected) {
        filteredRepos.forEach((r) => next.delete(r.id));
      } else {
        filteredRepos.forEach((r) => {
          next.add(r.id);
          ensureRepoConfig(r);
          void loadBranches(r);
        });
      }
      return next;
    });
  };

  const updateRepoConfig = (id: string, patch: Partial<{ branch: string; folder: string }>) => {
    setRepoConfig((prev) => {
      const base = prev[id] || { branch: 'main', folder: 'src/test' };
      return { ...prev, [id]: { ...base, ...patch } };
    });
  };

  const importSelected = async () => {
    const repos = githubRepos
      .filter((r) => selectedRepos.has(r.id))
      .map((r) => {
        const cfg = repoConfig[r.id];
        return {
          ...r,
          branch: (cfg?.branch || r.defaultBranch || 'main').trim(),
          defaultBranch: (cfg?.branch || r.defaultBranch || 'main').trim(),
          folder: (cfg?.folder || 'src/test').trim() || 'src/test',
          automationFolder: (cfg?.folder || 'src/test').trim() || 'src/test',
        };
      });
    if (repos.length === 0) {
      setError('Select at least one GitHub project');
      return;
    }
    const missing = repos.find((r) => !r.branch || !r.folder);
    if (missing) {
      setError('Choose a branch and target folder for each selected repository.');
      return;
    }
    setBusy(true);
    setError(null);
    try {
      const res = await fetch('/api/projects/import-github', {
        method: 'POST',
        credentials: 'include',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ repos }),
      });
      const json = await res.json();
      if (!res.ok || !json.success) {
        setError(json.message || 'Import failed');
        return;
      }
      const n = Array.isArray(json.data) ? json.data.length : 0;
      setStatusMsg(json.message || `Added ${n} project${n === 1 ? '' : 's'} from GitHub`);
      setSelectedRepos(new Set());
      setRepoConfig({});
      setPickerOpen(false);
      onRefresh();
    } catch {
      setError('Network error during import');
    } finally {
      setBusy(false);
    }
  };

  const create = async (e: React.FormEvent) => {
    e.preventDefault();
    setBusy(true);
    setError(null);
    try {
      const res = await fetch('/api/projects', {
        method: 'POST',
        credentials: 'include',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          name,
          projectKey,
          description,
          framework,
          sourceRepoUrl,
          sourceBranch,
          automationRepoUrl,
          defaultRepoUrl: automationRepoUrl,
          defaultBranch,
          automationFolder,
          gitProvider: sourceRepoUrl.includes('github.com') ? 'GITHUB' : 'GITLAB',
        }),
      });
      const json = await res.json();
      if (!res.ok || !json.success) {
        setError(json.message || 'Create failed');
        return;
      }
      setShowForm(false);
      setName('');
      setProjectKey('');
      setDescription('');
      onRefresh();
    } catch {
      setError('Network error');
    } finally {
      setBusy(false);
    }
  };

  const remove = async (id: string) => {
    if (!confirm('Delete this project?')) return;
    await fetch(`/api/projects/${id}`, { method: 'DELETE', credentials: 'include' });
    onRefresh();
  };

  const simulatePush = async (key: string) => {
    setStatusMsg(null);
    setBusy(true);
    try {
      const res = await fetch(
        `/api/webhooks/gitlab/simulate-push?projectKey=${encodeURIComponent(key)}`,
        { method: 'POST', credentials: 'include' }
      );
      const json = await res.json();
      if (!res.ok || !json.success) {
        setStatusMsg(json.message || 'Simulate push failed');
        return;
      }
      setStatusMsg(
        `Sample change processed. Draft ${json.data?.generationId || ''} is ready — open Create Automation to continue.`
      );
      onRefresh();
    } catch {
      setStatusMsg('Simulate push network error');
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="tab-placeholder-view">
      {onBackHome && <BackToHome onBack={onBackHome} />}

      <div className="projects-header-row">
        <div>
          <h2>Projects</h2>
          <p>
            Each project links an <strong>application repository</strong> (what you test) with a{' '}
            <strong>test repository</strong> (where AutoCase writes automation). Import from GitHub or
            add a project manually.
          </p>
        </div>
        <div className="projects-header-actions">
          <button
            className="btn-github-cta"
            type="button"
            onClick={() => {
              setPickerOpen(true);
              setShowForm(false);
            }}
          >
            <GithubMark />
            {connectedAccount ? 'Choose from GitHub' : 'Import from GitHub'}
          </button>
          <button
            className="btn-secondary-sm"
            type="button"
            onClick={() => {
              setShowForm(!showForm);
              if (!showForm) setPickerOpen(false);
            }}
          >
            {showForm ? 'Cancel' : 'Add project'}
          </button>
        </div>
      </div>

      {statusMsg && <p className="projects-banner-ok">{statusMsg}</p>}

      {pickerOpen && (
        <section className="github-picker" aria-label="Select GitHub projects">
          <div className="github-picker-head">
            <div>
              <p className="github-picker-eyebrow">Import from GitHub</p>
              <h3>Select repositories to add as projects</h3>
              <p>
                {connectedAccount
                  ? `Signed in as ${connectedAccount}. Select the repositories you want, then click Import.`
                  : 'Sign in with GitHub first so we can show your repositories.'}
              </p>
            </div>
            <button
              type="button"
              className="github-picker-close"
              aria-label="Close picker"
              onClick={() => setPickerOpen(false)}
            >
              ×
            </button>
          </div>

          <div className="github-picker-steps">
            <div className={`github-step ${connectedAccount ? 'done' : 'active'}`}>
              <span className="github-step-num">1</span>
              <div>
                <strong>Sign in with GitHub</strong>
                <span>Allow AutoCase to list your repositories</span>
              </div>
            </div>
            <div className="github-step-line" />
            <div className={`github-step ${connectedAccount ? 'active' : ''}`}>
              <span className="github-step-num">2</span>
              <div>
                <strong>Select repositories</strong>
                <span>Choose which ones become AutoCase projects</span>
              </div>
            </div>
            <div className="github-step-line" />
            <div className={`github-step ${selectedCount > 0 ? 'active' : ''}`}>
              <span className="github-step-num">3</span>
              <div>
                <strong>Branch &amp; folder</strong>
                <span>Set the branch and test folder for each selection</span>
              </div>
            </div>
          </div>

          <div className="github-picker-toolbar">
            {githubOauthLive && githubLoginUrl ? (
              <a className="btn-github-cta" href={githubLoginUrl}>
                <GithubMark />
                {connectedAccount ? 'Sign in again' : 'Sign in with GitHub'}
              </a>
            ) : (
              <p className="text-muted github-oauth-hint">
                GitHub sign-in is not available yet. Ask your admin to enable it, or add a project with
                repository URLs manually.
              </p>
            )}
            <div className="github-picker-toolbar-right">
              <input
                className="form-input github-repo-search"
                placeholder="Search repositories…"
                value={repoQuery}
                onChange={(e) => setRepoQuery(e.target.value)}
                aria-label="Search repositories"
              />
              <button
                className="btn-secondary-sm"
                type="button"
                disabled={loadingRepos}
                onClick={loadGithubRepos}
              >
                {loadingRepos ? 'Loading…' : 'Refresh list'}
              </button>
            </div>
          </div>

          {reposMessage && <p className="github-repos-meta">{reposMessage}</p>}
          {error && <p className="delivery-error">{error}</p>}

          <div className="github-repo-list-head">
            <label className="github-select-all">
              <input
                type="checkbox"
                checked={allFilteredSelected}
                onChange={toggleSelectAllFiltered}
                disabled={filteredRepos.length === 0}
              />
              Select all{repoQuery ? ' matching' : ''} ({filteredRepos.length})
            </label>
            <span className="github-selected-count">
              {selectedCount} selected
            </span>
          </div>

          {loadingRepos ? (
            <div className="github-repo-loading">
              <div className="spinner" />
              <span>Loading your GitHub repositories…</span>
            </div>
          ) : (
            <div className="github-repo-list">
              {filteredRepos.map((repo) => {
                const selected = selectedRepos.has(repo.id);
                const title = repo.fullName || repo.name;
                const cfg = repoConfig[repo.id] || {
                  branch: repo.defaultBranch || 'main',
                  folder: 'src/test',
                  branches: [repo.defaultBranch || 'main'],
                };
                return (
                  <div
                    key={repo.id}
                    className={`github-repo-option ${selected ? 'selected' : ''}`}
                  >
                    <button
                      type="button"
                      className="github-repo-select-row"
                      onClick={() => toggleRepo(repo.id)}
                      aria-pressed={selected}
                    >
                      <span className={`github-repo-check ${selected ? 'on' : ''}`} aria-hidden>
                        {selected ? '✓' : ''}
                      </span>
                      <span className="github-repo-body">
                        <span className="github-repo-title">
                          {title}
                          {repo.private === 'true' && <span className="github-private-pill">Private</span>}
                        </span>
                        <span className="github-repo-url">{repo.url}</span>
                        {repo.description ? (
                          <span className="github-repo-desc">{repo.description}</span>
                        ) : null}
                      </span>
                      <span className="github-repo-meta">{cfg.branch || repo.defaultBranch || 'main'}</span>
                    </button>

                    {selected && (
                      <div
                        className="github-repo-config"
                        onClick={(e) => e.stopPropagation()}
                        onKeyDown={(e) => e.stopPropagation()}
                      >
                        <label className="github-repo-config-field">
                          <span>Branch</span>
                          {cfg.branches && cfg.branches.length > 1 ? (
                            <select
                              className="form-select"
                              value={cfg.branch}
                              onChange={(e) => updateRepoConfig(repo.id, { branch: e.target.value })}
                            >
                              {cfg.branches.map((b) => (
                                <option key={b} value={b}>
                                  {b}
                                </option>
                              ))}
                            </select>
                          ) : (
                            <input
                              className="form-input font-mono"
                              value={cfg.branch}
                              onChange={(e) => updateRepoConfig(repo.id, { branch: e.target.value })}
                              placeholder="main"
                            />
                          )}
                        </label>
                        <label className="github-repo-config-field">
                          <span>Test folder</span>
                          <input
                            className="form-input font-mono"
                            value={cfg.folder}
                            onChange={(e) => updateRepoConfig(repo.id, { folder: e.target.value })}
                            placeholder="src/test"
                            list={`folder-suggestions-${repo.id}`}
                          />
                          <datalist id={`folder-suggestions-${repo.id}`}>
                            <option value="src/test" />
                            <option value="src/test/java" />
                            <option value="tests" />
                            <option value="tests/e2e" />
                            <option value="e2e" />
                            <option value="cypress/e2e" />
                          </datalist>
                        </label>
                        <p className="github-repo-config-hint">
                          Generated files are written under this folder on the test repo branch above.
                        </p>
                      </div>
                    )}
                  </div>
                );
              })}
              {filteredRepos.length === 0 && (
                <p className="text-muted github-empty">
                  {githubRepos.length === 0
                    ? 'No repositories yet. Login with GitHub, then refresh.'
                    : 'No repositories match your search.'}
                </p>
              )}
            </div>
          )}

          <div className="github-picker-footer">
            <button type="button" className="btn-secondary-sm" onClick={() => setPickerOpen(false)}>
              Cancel
            </button>
            <button
              type="button"
              className="btn-primary-sm"
              disabled={busy || selectedCount === 0}
              onClick={importSelected}
            >
              {busy
                ? 'Importing…'
                : `Import ${selectedCount || 0} selected`}
            </button>
          </div>
        </section>
      )}

      {showForm && (
        <form className="placeholder-card" onSubmit={create} style={{ marginBottom: 16 }}>
          <h3>Add a project</h3>
          <p className="text-muted" style={{ marginBottom: 12 }}>
            Provide the application repository you want to test and the test repository where code should
            be written.
          </p>
          {error && <p className="delivery-error">{error}</p>}
          <div className="step-form-grid">
            <div className="form-group">
              <label>Project name</label>
              <input className="form-input" value={name} onChange={(e) => setName(e.target.value)} required />
            </div>
            <div className="form-group">
              <label>Short key</label>
              <input
                className="form-input font-mono"
                value={projectKey}
                onChange={(e) => setProjectKey(e.target.value.toUpperCase())}
                required
                maxLength={20}
                placeholder="e.g. ECOM"
              />
            </div>
          </div>
          <div className="form-group">
            <label>Description</label>
            <input className="form-input" value={description} onChange={(e) => setDescription(e.target.value)} />
          </div>
          <div className="form-group">
            <label>Application repository (what you test)</label>
            <input
              className="form-input font-mono"
              value={sourceRepoUrl}
              onChange={(e) => setSourceRepoUrl(e.target.value)}
              placeholder="https://github.com/org/your-app.git"
            />
          </div>
          <div className="step-form-grid">
            <div className="form-group">
              <label>Application branch</label>
              <input
                className="form-input font-mono"
                value={sourceBranch}
                onChange={(e) => setSourceBranch(e.target.value)}
                placeholder="main"
              />
            </div>
            <div className="form-group">
              <label>Test repository branch</label>
              <input
                className="form-input font-mono"
                value={defaultBranch}
                onChange={(e) => setDefaultBranch(e.target.value)}
                placeholder="main"
              />
            </div>
          </div>
          <div className="form-group">
            <label>Test repository (where tests are written)</label>
            <input
              className="form-input font-mono"
              value={automationRepoUrl}
              onChange={(e) => setAutomationRepoUrl(e.target.value)}
              placeholder="https://github.com/org/your-app-automation.git"
            />
          </div>
          <div className="form-group">
            <label>Test folder (path inside the test repo)</label>
            <input
              className="form-input font-mono"
              value={automationFolder}
              onChange={(e) => setAutomationFolder(e.target.value)}
              placeholder="src/test"
              list="manual-folder-suggestions"
            />
            <datalist id="manual-folder-suggestions">
              <option value="src/test" />
              <option value="src/test/java" />
              <option value="tests" />
              <option value="tests/e2e" />
              <option value="e2e" />
            </datalist>
          </div>
          <div className="form-group">
            <label>Automation framework</label>
            <select className="form-select" value={framework} onChange={(e) => setFramework(e.target.value)}>
              <option>Java + Selenium + Cucumber + POM</option>
              <option>Java + Selenium</option>
              <option>TypeScript + Playwright</option>
            </select>
          </div>
          <button className="btn-primary-sm" type="submit" disabled={busy}>
            {busy ? 'Saving…' : 'Save project'}
          </button>
        </form>
      )}

      <div className="projects-grid-view">
        {pagedProjects.map((p) => (
          <div key={p.id} className="placeholder-card">
            <span className="badge-status-completed">{p.framework || 'Java + Selenium'}</span>
            <h3>{p.name}</h3>
            <p>
              Key: <strong>{p.projectKey}</strong> · Branch: {p.defaultBranch || 'main'} · Folder:{' '}
              {p.automationFolder || 'src/test'}
            </p>
            <p className="text-muted" style={{ fontSize: '0.8rem', marginTop: 6 }}>
              <strong>Application:</strong> {p.sourceRepoUrl || 'Not set'}
              {p.sourceBranch ? ` (${p.sourceBranch})` : ''}
            </p>
            <p className="text-muted" style={{ fontSize: '0.8rem' }}>
              <strong>Tests:</strong> {p.automationRepoUrl || p.defaultRepoUrl || 'Not set'}
              {p.automationFolder ? ` → ${p.automationFolder}` : ''}
            </p>
            <p className="text-muted" style={{ fontSize: '0.85rem', marginTop: 8 }}>
              {p.description}
            </p>
            <div style={{ display: 'flex', gap: 8, marginTop: 12, flexWrap: 'wrap' }}>
              <button className="btn-primary-sm" onClick={onCreateAutomation}>
                Create Automation
              </button>
              <button
                className="btn-secondary-sm"
                type="button"
                disabled={busy}
                onClick={() => simulatePush(p.projectKey)}
              >
                Try sample change
              </button>
              <button className="btn-secondary-sm" onClick={() => remove(p.id)}>
                Delete
              </button>
            </div>
          </div>
        ))}
        {projects.length === 0 && !pickerOpen && (
          <div className="projects-empty-cta">
            <GithubMark large />
            <h3>No projects yet</h3>
            <p>Import repositories from GitHub, or add a project with your Git URLs.</p>
            <button className="btn-github-cta" type="button" onClick={() => setPickerOpen(true)}>
              <GithubMark />
              Import from GitHub
            </button>
          </div>
        )}
      </div>

      {projects.length > 0 && (
        <PaginationBar
          page={page}
          pageSize={PROJECTS_PAGE_SIZE}
          total={projects.length}
          onPageChange={setPage}
          label="projects"
        />
      )}
    </div>
  );
};

const GithubMark: React.FC<{ large?: boolean }> = ({ large }) => (
  <svg
    width={large ? 36 : 16}
    height={large ? 36 : 16}
    viewBox="0 0 16 16"
    fill="currentColor"
    aria-hidden
  >
    <path d="M8 0C3.58 0 0 3.58 0 8c0 3.54 2.29 6.53 5.47 7.59.4.07.55-.17.55-.38 0-.19-.01-.82-.01-1.49-2.01.37-2.53-.49-2.69-.94-.09-.23-.48-.94-.82-1.13-.28-.15-.68-.52-.01-.53.63-.01 1.08.58 1.23.82.72 1.21 1.87.87 2.33.66.07-.52.28-.87.51-1.07-1.78-.2-3.64-.89-3.64-3.95 0-.87.31-1.59.82-2.15-.08-.2-.36-1.02.08-2.12 0 0 .67-.21 2.2.82.64-.18 1.32-.27 2-.27.68 0 1.36.09 2 .27 1.53-1.04 2.2-.82 2.2-.82.44 1.1.16 1.92.08 2.12.51.56.82 1.27.82 2.15 0 3.07-1.87 3.75-3.65 3.95.29.25.54.73.54 1.48 0 1.07-.01 1.93-.01 2.2 0 .21.15.46.55.38A8.013 8.013 0 0016 8c0-4.42-3.58-8-8-8z" />
  </svg>
);
