import React, { useState } from 'react';
import { AutoCaseLogo } from './AutoCaseLogo';
import { useAuth } from '../context/AuthContext';
import { Clock, Ban, RefreshCw, LogOut, CheckCircle2 } from 'lucide-react';

function statusLabel(status?: string): string {
  switch ((status || '').toUpperCase()) {
    case 'ACTIVE':
      return 'Approved';
    case 'DENIED':
      return 'Denied';
    case 'PENDING_APPROVAL':
      return 'Pending';
    case 'INACTIVE':
      return 'Inactive';
    default:
      return status || 'Unknown';
  }
}

function statusTone(status?: string): 'ok' | 'warn' | 'danger' {
  const s = (status || '').toUpperCase();
  if (s === 'ACTIVE') return 'ok';
  if (s === 'DENIED') return 'danger';
  return 'warn';
}

export const AccessPendingScreen: React.FC = () => {
  const { user, logout, refreshUser } = useAuth();
  const [checking, setChecking] = useState(false);
  const [feedback, setFeedback] = useState<string | null>(null);
  const denied = user?.status === 'DENIED';
  const approved = user?.status === 'ACTIVE';
  const tone = statusTone(user?.status);

  const handleCheck = async () => {
    setChecking(true);
    setFeedback(null);
    try {
      const latest = await refreshUser();
      if (!latest) {
        setFeedback('Could not reach the server. Is the backend running on port 8080?');
        return;
      }
      const label = statusLabel(latest.status);
      if (latest.status === 'ACTIVE') {
        setFeedback('Status: Approved — opening AutoCase…');
      } else if (latest.status === 'DENIED') {
        setFeedback('Status: Denied — an admin blocked this account.');
      } else {
        setFeedback(`Status: ${label} — still waiting for an admin to approve you.`);
      }
    } catch {
      setFeedback('Status check failed. Try again in a moment.');
    } finally {
      setChecking(false);
    }
  };

  return (
    <div className="auth-page-wrapper">
      <div className="auth-page-card access-gate-card">
        <AutoCaseLogo size={48} dark className="auth-logo-mark" />
        <h1>
          Auto<span className="brand-case">Case</span>
        </h1>

        <div className={`access-status-badge ${tone}`} role="status" aria-live="polite">
          {approved ? <CheckCircle2 size={16} /> : denied ? <Ban size={16} /> : <Clock size={16} />}
          <span>Status: {statusLabel(user?.status)}</span>
        </div>

        {denied ? (
          <>
            <div className="access-gate-icon denied">
              <Ban size={28} />
            </div>
            <h2>Access denied</h2>
            <p className="auth-page-tagline">
              An administrator denied access for <strong>{user?.email}</strong>. Contact your AutoCase
              admin if you believe this is a mistake.
            </p>
          </>
        ) : approved ? (
          <>
            <div className="access-gate-icon pending" style={{ background: '#dcfce7', color: '#166534' }}>
              <CheckCircle2 size={28} />
            </div>
            <h2>Access approved</h2>
            <p className="auth-page-tagline">
              <strong>{user?.email}</strong> is approved. Loading your workspace…
            </p>
          </>
        ) : (
          <>
            <div className="access-gate-icon pending">
              <Clock size={28} />
            </div>
            <h2>Waiting for admin approval</h2>
            <p className="auth-page-tagline">
              You verified <strong>{user?.email}</strong>. An admin has been notified and must approve
              your access before you can use AutoCase.
            </p>
          </>
        )}

        {feedback && (
          <div
            className={`access-status-feedback ${
              approved ? 'ok' : denied ? 'danger' : 'warn'
            }`}
            role="status"
            aria-live="polite"
          >
            {feedback}
          </div>
        )}

        <div className="access-gate-actions">
          {!denied && (
            <button
              type="button"
              className="btn-primary auth-submit-btn"
              onClick={() => void handleCheck()}
              disabled={checking}
            >
              <RefreshCw size={16} className={checking ? 'spin' : undefined} />
              <span>{checking ? 'Checking…' : 'Check approval status'}</span>
            </button>
          )}
          <button type="button" className="btn-secondary auth-submit-btn" onClick={() => logout()}>
            <LogOut size={16} />
            <span>Sign out</span>
          </button>
        </div>
      </div>
    </div>
  );
};
