import React from 'react';
import { AutoCaseLogo } from './AutoCaseLogo';
import { useAuth } from '../context/AuthContext';
import { Clock, Ban, RefreshCw, LogOut } from 'lucide-react';

export const AccessPendingScreen: React.FC = () => {
  const { user, logout, refreshUser } = useAuth();
  const denied = user?.status === 'DENIED';

  return (
    <div className="auth-page-wrapper">
      <div className="auth-page-card access-gate-card">
        <AutoCaseLogo size={48} dark className="auth-logo-mark" />
        <h1>
          Auto<span className="brand-case">Case</span>
        </h1>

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

        <div className="access-gate-actions">
          {!denied && (
            <button type="button" className="btn-primary auth-submit-btn" onClick={() => refreshUser()}>
              <RefreshCw size={16} />
              <span>Check approval status</span>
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
