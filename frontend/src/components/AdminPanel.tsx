import React, { useEffect, useMemo, useState } from 'react';
import { RefreshCw, Search, ScrollText } from 'lucide-react';
import type { User } from '../types';
import { PaginationBar, paginateSlice } from './PaginationBar';

interface RoleInfo {
  id: string;
  name: string;
  description: string;
  permissions: string[];
}

interface OrgAnalytics {
  totalUsers: number;
  activeUsers: number;
  inactiveUsers: number;
  projects: number;
  scenariosGenerated: number;
  codeFilesGenerated: number;
  validationPassed: number;
  validationFailed: number;
  executionNotRun: number;
  mergeRequestsDelivered: number;
  estimatedMinutesSaved: number;
}

interface AuditEvent {
  id: string;
  actorEmail: string;
  action: string;
  details?: string;
  outcome?: string;
  entityType?: string;
  entityId?: string;
  createdAt?: string;
}

type AuditTone = 'success' | 'danger' | 'warning' | 'info';

function auditTone(action: string, outcome?: string): AuditTone {
  const a = `${action} ${outcome || ''}`.toUpperCase();
  if (a.includes('FAIL') || a.includes('DENIED') || a.includes('ERROR')) return 'danger';
  if (a.includes('PENDING') || a.includes('WARN') || a.includes('NOT_RUN')) return 'warning';
  if (a.includes('SUCCESS') || a.includes('APPROVED') || a.includes('DELIVER') || a.includes('PASSED')) {
    return 'success';
  }
  return 'info';
}

function formatActionLabel(action: string): string {
  return action
    .replace(/_/g, ' ')
    .toLowerCase()
    .replace(/\b\w/g, (c) => c.toUpperCase());
}

function formatAuditWhen(iso?: string): { date: string; time: string; relative: string } {
  if (!iso) return { date: '—', time: '', relative: '' };
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return { date: iso, time: '', relative: '' };
  const date = d.toLocaleDateString(undefined, { month: 'short', day: 'numeric', year: 'numeric' });
  const time = d.toLocaleTimeString(undefined, { hour: 'numeric', minute: '2-digit' });
  const diffMs = Date.now() - d.getTime();
  const mins = Math.floor(diffMs / 60000);
  let relative = '';
  if (mins < 1) relative = 'Just now';
  else if (mins < 60) relative = `${mins}m ago`;
  else if (mins < 1440) relative = `${Math.floor(mins / 60)}h ago`;
  else relative = `${Math.floor(mins / 1440)}d ago`;
  return { date, time, relative };
}

interface AdminPanelProps {
  section: string;
}

async function apiJson<T>(url: string, init?: RequestInit): Promise<{ ok: boolean; data?: T; message?: string }> {
  const res = await fetch(url, { credentials: 'include', ...init });
  const text = await res.text();
  if (!text) return { ok: false, message: 'Empty response' };
  try {
    const json = JSON.parse(text);
    return { ok: res.ok && json.success, data: json.data as T, message: json.message };
  } catch {
    return { ok: false, message: 'Invalid JSON' };
  }
}

const AUDIT_PAGE_SIZE = 12;

export const AdminPanel: React.FC<AdminPanelProps> = ({ section }) => {
  const [users, setUsers] = useState<User[]>([]);
  const [roles, setRoles] = useState<RoleInfo[]>([]);
  const [org, setOrg] = useState<OrgAnalytics | null>(null);
  const [audits, setAudits] = useState<AuditEvent[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [busyId, setBusyId] = useState<string | null>(null);
  const [auditQuery, setAuditQuery] = useState('');
  const [auditToneFilter, setAuditToneFilter] = useState<'all' | AuditTone>('all');
  const [auditPage, setAuditPage] = useState(1);
  const [auditRefreshing, setAuditRefreshing] = useState(false);

  const filteredAudits = useMemo(() => {
    const q = auditQuery.trim().toLowerCase();
    return audits.filter((a) => {
      const tone = auditTone(a.action, a.outcome);
      if (auditToneFilter !== 'all' && tone !== auditToneFilter) return false;
      if (!q) return true;
      const hay = `${a.action} ${a.actorEmail} ${a.details || ''} ${a.outcome || ''} ${a.entityType || ''} ${a.entityId || ''}`.toLowerCase();
      return hay.includes(q);
    });
  }, [audits, auditQuery, auditToneFilter]);

  useEffect(() => {
    setAuditPage(1);
  }, [auditQuery, auditToneFilter, audits.length]);

  const load = async () => {
    setError(null);
    if (section === 'admin-users' || section === 'admin-overview') {
      const u = await apiJson<User[]>('/api/admin/users');
      if (u.ok && u.data) setUsers(u.data);
      else if (!u.ok) setError(u.message || 'Failed to load users');
    }
    if (section === 'admin-roles') {
      const r = await apiJson<RoleInfo[]>('/api/admin/roles');
      if (r.ok && r.data) setRoles(r.data);
      else if (!r.ok) setError(r.message || 'Failed to load roles');
    }
    if (section === 'admin-analytics' || section === 'admin-overview') {
      const a = await apiJson<OrgAnalytics>('/api/analytics/organization');
      if (a.ok && a.data) setOrg(a.data);
    }
    if (section === 'admin-audit') {
      const logs = await apiJson<AuditEvent[]>('/api/admin/audit-logs');
      if (logs.ok && logs.data) setAudits(logs.data);
      else if (!logs.ok) setError(logs.message || 'Failed to load audit logs');
    }
  };

  useEffect(() => {
    load();
  }, [section]);

  const updateUser = async (id: string, body: Record<string, string>) => {
    setBusyId(id);
    const res = await apiJson<User>(`/api/admin/users/${id}`, {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(body),
    });
    setBusyId(null);
    if (!res.ok) {
      setError(res.message || 'Update failed');
      return;
    }
    await load();
  };

  if (section === 'admin-overview') {
    return (
      <div className="tab-placeholder-view">
        <h2>Admin Dashboard</h2>
        <p>Organization overview for Super Admin / Admin roles.</p>
        {error && <p className="delivery-error">{error}</p>}
        <div className="projects-grid-view">
          <div className="placeholder-card"><h3>{org?.totalUsers ?? '—'}</h3><p>Total users</p></div>
          <div className="placeholder-card"><h3>{org?.activeUsers ?? '—'}</h3><p>Active users</p></div>
          <div className="placeholder-card"><h3>{org?.projects ?? '—'}</h3><p>Projects</p></div>
          <div className="placeholder-card"><h3>{org?.scenariosGenerated ?? '—'}</h3><p>Scenarios generated</p></div>
          <div className="placeholder-card"><h3>{org?.mergeRequestsDelivered ?? '—'}</h3><p>MRs delivered</p></div>
          <div className="placeholder-card"><h3>{users.length}</h3><p>Managed accounts</p></div>
        </div>
      </div>
    );
  }

  if (section === 'admin-users') {
    const pending = users.filter((u) => u.status === 'PENDING_APPROVAL');
    const others = users.filter((u) => u.status !== 'PENDING_APPROVAL');

    const approve = async (id: string, role?: string) => {
      setBusyId(id);
      const res = await apiJson<User>(`/api/admin/users/${id}/approve`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(role ? { role } : {}),
      });
      setBusyId(null);
      if (!res.ok) {
        setError(res.message || 'Approve failed');
        return;
      }
      await load();
    };

    const deny = async (id: string) => {
      setBusyId(id);
      const res = await apiJson<User>(`/api/admin/users/${id}/deny`, { method: 'POST' });
      setBusyId(null);
      if (!res.ok) {
        setError(res.message || 'Deny failed');
        return;
      }
      await load();
    };

    return (
      <div className="tab-placeholder-view">
        <h2>User Management</h2>
        <p>Approve access requests, assign roles, and activate or deactivate accounts.</p>
        {error && <p className="delivery-error">{error}</p>}

        {pending.length > 0 && (
          <section className="admin-pending-block" aria-label="Pending access requests">
            <h3>Pending access ({pending.length})</h3>
            <div className="admin-table">
              {pending.map((u) => (
                <div key={u.id} className="admin-row admin-row-pending">
                  <div>
                    <strong>{u.fullName}</strong>
                    <div className="text-muted">{u.email}</div>
                    <div className="text-muted">{u.team} · requested access</div>
                  </div>
                  <div className="admin-actions">
                    <span className="status-chip warn">PENDING</span>
                    <select
                      className="form-select"
                      id={`role-${u.id}`}
                      defaultValue="ROLE_DEVELOPER_QA"
                      disabled={busyId === u.id}
                    >
                      <option value="ROLE_SUPER_ADMIN">Super Admin</option>
                      <option value="ROLE_ADMIN">Admin</option>
                      <option value="ROLE_DEVELOPER_QA">Developer/QA</option>
                      <option value="ROLE_VIEWER">Viewer</option>
                    </select>
                    <button
                      className="btn-primary-sm"
                      disabled={busyId === u.id}
                      onClick={() => {
                        const sel = document.getElementById(`role-${u.id}`) as HTMLSelectElement | null;
                        approve(u.id, sel?.value);
                      }}
                    >
                      Approve
                    </button>
                    <button
                      className="btn-secondary-sm"
                      disabled={busyId === u.id}
                      onClick={() => deny(u.id)}
                    >
                      Deny
                    </button>
                  </div>
                </div>
              ))}
            </div>
          </section>
        )}

        <h3 className="admin-users-subtitle">All users</h3>
        <div className="admin-table">
          {others.map((u) => (
            <div key={u.id} className="admin-row">
              <div>
                <strong>{u.fullName}</strong>
                <div className="text-muted">{u.email}</div>
                <div className="text-muted">{u.team} · {u.roles?.join(', ')}</div>
              </div>
              <div className="admin-actions">
                <span className={`status-chip ${u.status === 'ACTIVE' ? 'ok' : 'warn'}`}>{u.status}</span>
                <select
                  className="form-select"
                  defaultValue={u.roles?.[0] || 'ROLE_DEVELOPER_QA'}
                  disabled={busyId === u.id}
                  onChange={(e) => updateUser(u.id, { role: e.target.value })}
                >
                  <option value="ROLE_SUPER_ADMIN">Super Admin</option>
                  <option value="ROLE_ADMIN">Admin</option>
                  <option value="ROLE_PROJECT_MANAGER">Project Manager</option>
                  <option value="ROLE_DEVELOPER_QA">Developer/QA</option>
                  <option value="ROLE_REVIEWER">Reviewer</option>
                  <option value="ROLE_VIEWER">Viewer</option>
                </select>
                <button
                  className="btn-secondary-sm"
                  disabled={busyId === u.id}
                  onClick={() =>
                    updateUser(u.id, { status: u.status === 'ACTIVE' ? 'INACTIVE' : 'ACTIVE' })
                  }
                >
                  {u.status === 'ACTIVE' ? 'Deactivate' : 'Activate'}
                </button>
              </div>
            </div>
          ))}
        </div>
      </div>
    );
  }

  if (section === 'admin-roles') {
    return (
      <div className="tab-placeholder-view">
        <h2>Roles & Permissions</h2>
        {error && <p className="delivery-error">{error}</p>}
        <div className="projects-grid-view">
          {roles.map((r) => (
            <div key={r.id} className="placeholder-card">
              <h3>{r.name}</h3>
              <p>{r.description}</p>
              <p className="text-muted" style={{ fontSize: '0.8rem' }}>
                {r.permissions?.slice(0, 8).join(', ')}
                {r.permissions?.length > 8 ? '…' : ''}
              </p>
            </div>
          ))}
        </div>
      </div>
    );
  }

  if (section === 'admin-analytics') {
    return (
      <div className="tab-placeholder-view">
        <h2>Organization Analytics</h2>
        <p>Validation and execution metrics kept separate (blueprint §7).</p>
        {org ? (
          <div className="projects-grid-view">
            {(
              [
                ['Users', org.totalUsers],
                ['Active', org.activeUsers],
                ['Projects', org.projects],
                ['Scenarios', org.scenariosGenerated],
                ['Code files', org.codeFilesGenerated],
                ['Validation passed', org.validationPassed],
                ['Execution not run', org.executionNotRun],
                ['MRs delivered', org.mergeRequestsDelivered],
                ['Minutes saved', org.estimatedMinutesSaved],
              ] as [string, number][]
            ).map(([label, value]) => (
              <div key={label} className="placeholder-card">
                <h3>{value}</h3>
                <p>{label}</p>
              </div>
            ))}
          </div>
        ) : (
          <p className="text-muted">Loading…</p>
        )}
      </div>
    );
  }

  if (section === 'admin-audit') {
    const paged = paginateSlice(filteredAudits, auditPage, AUDIT_PAGE_SIZE);
    const successCount = audits.filter((a) => auditTone(a.action, a.outcome) === 'success').length;
    const dangerCount = audits.filter((a) => auditTone(a.action, a.outcome) === 'danger').length;

    const refreshAudits = async () => {
      setAuditRefreshing(true);
      await load();
      setAuditRefreshing(false);
    };

    return (
      <div className="tab-placeholder-view audit-log-panel">
        <div className="audit-log-header">
          <div>
            <h2>Audit Logs</h2>
            <p className="section-description">
              Pipeline and access events across AutoCase. Newest activity first.
            </p>
          </div>
          <button
            type="button"
            className="btn-secondary-sm audit-log-refresh"
            onClick={() => void refreshAudits()}
            disabled={auditRefreshing}
          >
            <RefreshCw size={14} className={auditRefreshing ? 'spin' : undefined} />
            <span>{auditRefreshing ? 'Refreshing…' : 'Refresh'}</span>
          </button>
        </div>

        {error && <p className="delivery-error">{error}</p>}

        <div className="audit-log-summary">
          <div className="audit-log-stat">
            <strong>{audits.length}</strong>
            <span>Recent events</span>
          </div>
          <div className="audit-log-stat ok">
            <strong>{successCount}</strong>
            <span>Successful</span>
          </div>
          <div className="audit-log-stat danger">
            <strong>{dangerCount}</strong>
            <span>Failed / denied</span>
          </div>
        </div>

        <div className="audit-log-toolbar">
          <div className="audit-log-search">
            <Search size={16} className="audit-log-search-icon" />
            <input
              type="search"
              value={auditQuery}
              onChange={(e) => setAuditQuery(e.target.value)}
              placeholder="Filter by action, user, or details…"
              aria-label="Filter audit logs"
            />
          </div>
          <div className="audit-log-filters" role="group" aria-label="Filter by outcome">
            {(
              [
                ['all', 'All'],
                ['success', 'Success'],
                ['danger', 'Failed'],
                ['warning', 'Warning'],
                ['info', 'Other'],
              ] as const
            ).map(([key, label]) => (
              <button
                key={key}
                type="button"
                className={`audit-filter-chip ${auditToneFilter === key ? 'active' : ''}`}
                onClick={() => setAuditToneFilter(key)}
              >
                {label}
              </button>
            ))}
          </div>
        </div>

        <div className="audit-log-list" role="list">
          {paged.map((a) => {
            const tone = auditTone(a.action, a.outcome);
            const when = formatAuditWhen(a.createdAt);
            return (
              <article key={a.id} className={`audit-log-card tone-${tone}`} role="listitem">
                <div className="audit-log-when">
                  <span className="audit-log-relative">{when.relative || '—'}</span>
                  <span className="audit-log-absolute">
                    {when.date}
                    {when.time ? ` · ${when.time}` : ''}
                  </span>
                </div>
                <div className="audit-log-body">
                  <div className="audit-log-topline">
                    <span className={`audit-action-badge tone-${tone}`}>{formatActionLabel(a.action)}</span>
                    {a.outcome && (
                      <span className={`audit-outcome-pill tone-${tone}`}>{a.outcome}</span>
                    )}
                  </div>
                  <p className="audit-log-details">{a.details || 'No additional details.'}</p>
                  <div className="audit-log-meta">
                    <span className="audit-log-actor">{a.actorEmail || 'system'}</span>
                    {(a.entityType || a.entityId) && (
                      <span className="audit-log-entity">
                        {[a.entityType, a.entityId].filter(Boolean).join(' · ')}
                      </span>
                    )}
                  </div>
                </div>
              </article>
            );
          })}

          {filteredAudits.length === 0 && (
            <div className="audit-log-empty">
              <ScrollText size={28} />
              <p>{audits.length === 0 ? 'No audit events yet.' : 'No events match this filter.'}</p>
            </div>
          )}
        </div>

        <PaginationBar
          page={auditPage}
          pageSize={AUDIT_PAGE_SIZE}
          total={filteredAudits.length}
          onPageChange={setAuditPage}
          label="events"
        />
      </div>
    );
  }

  if (section === 'admin-settings') {
    return <AdminSystemSettings />;
  }

  return null;
};

const AdminSystemSettings: React.FC = () => {
  const [status, setStatus] = useState<Record<string, unknown> | null>(null);
  const [ai, setAi] = useState<Record<string, unknown> | null>(null);

  useEffect(() => {
    (async () => {
      try {
        const [s, a] = await Promise.all([
          fetch('/api/public/status').then((r) => r.json()),
          fetch('/api/ai/status', { credentials: 'include' }).then((r) => r.json()),
        ]);
        if (s?.success) setStatus(s.data);
        if (a?.success) setAi(a.data);
      } catch {
        /* ignore */
      }
    })();
  }, []);

  const row = (label: string, live: boolean | undefined, detail?: string) => (
    <div className="placeholder-card" key={label} style={{ marginBottom: 8 }}>
      <h3 style={{ marginBottom: 4 }}>
        {label}:{' '}
        <span style={{ color: live ? '#0a7a4a' : '#9a3412' }}>{live ? 'LIVE' : 'OFF / STUB'}</span>
      </h3>
      {detail && <p className="text-muted">{detail}</p>}
    </div>
  );

  return (
    <div className="tab-placeholder-view">
      <h2>System Settings</h2>
      <p className="text-muted">Live readiness from this deployment (refresh by reopening this tab).</p>
      {!status ? (
        <p>Loading status…</p>
      ) : (
        <>
          {row('Email OTP', Boolean(status.emailLive), 'Use Brevo/Resend HTTPS API on Render (SMTP often blocked).')}
          {row('Microsoft SSO', Boolean(status.microsoftLive || status.ssoLive))}
          {row('AI generation', Boolean(ai?.live), `Mode: ${String(ai?.mode || status.aiMode || 'STUB')}`)}
          {row('GitHub OAuth app', Boolean(status.githubOauthLive))}
          {row('GitLab OAuth app', Boolean(status.gitlabOauthLive))}
          {row('Jira OAuth app', Boolean(status.jiraOauthLive))}
        </>
      )}
      <div className="placeholder-card" style={{ marginTop: 12 }}>
        <h3>How users connect tools</h3>
        <p>
          Jira / GitHub / GitLab personal tokens are connected under <strong>Integrations</strong>.
          Server env vars remain optional for org-wide delivery defaults.
        </p>
      </div>
    </div>
  );
};
