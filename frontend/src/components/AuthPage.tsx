import React, { useEffect, useState } from 'react';
import { useAuth } from '../context/AuthContext';
import { Mail, ArrowRight, KeyRound, ArrowLeft, Lock } from 'lucide-react';
import { AutoCaseLogo } from './AutoCaseLogo';

/**
 * Single auth path for sign-in and new accounts:
 * email + password → inbox OTP. Backend creates the user on first verify.
 */
export const AuthPage: React.FC = () => {
  const { requestOtp, verifyOtp, refreshUser } = useAuth();
  const [step, setStep] = useState<'credentials' | 'otp'>('credentials');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [code, setCode] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [info, setInfo] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const [microsoftLive, setMicrosoftLive] = useState(false);
  const [microsoftLoginUrl, setMicrosoftLoginUrl] = useState('');
  const [emailLive, setEmailLive] = useState(false);

  useEffect(() => {
    (async () => {
      try {
        const res = await fetch('/api/public/status');
        const json = await res.json();
        if (json?.success && json.data) {
          const msLive = Boolean(json.data.microsoftLive || json.data.ssoLive);
          const msUrl = String(json.data.microsoftLoginUrl || json.data.ssoLoginUrl || '');
          setMicrosoftLive(msLive && Boolean(msUrl));
          setMicrosoftLoginUrl(msUrl);
          setEmailLive(Boolean(json.data.emailLive));
        }
      } catch {
        // ignore
      }
      const params = new URLSearchParams(window.location.search);
      if (params.get('microsoft') === 'success' || params.get('sso') === 'success') {
        await refreshUser();
        window.history.replaceState({}, '', window.location.pathname);
      }
      if (params.get('microsoft') === 'error' || params.get('sso') === 'error' || params.get('oauth') === 'error') {
        setError('Microsoft sign-in did not complete. You can use email and password instead.');
      }
    })();
  }, [refreshUser]);

  const friendlyError = (message?: string | null) => {
    const raw = (message || '').trim();
    if (!raw) return 'Something went wrong. Please try again.';
    const lower = raw.toLowerCase();
    if (
      lower.includes('smtp') ||
      lower.includes('mail') ||
      lower.includes('verification email') ||
      lower.includes('could not send') ||
      lower.includes('not configured')
    ) {
      if (microsoftLive) {
        return 'We could not email a code right now. Try again, or continue with Microsoft below.';
      }
      return 'We could not email a verification code right now. Please try again in a moment.';
    }
    return raw;
  };

  const handleRequestCode = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    setInfo(null);
    if (password.trim().length < 8) {
      setError('Password must be at least 8 characters.');
      return;
    }
    setSubmitting(true);
    try {
      if (!emailLive) {
        setError(
          microsoftLive
            ? 'Email delivery is not available yet. Use Microsoft below, or try again after mail is configured on the server.'
            : 'Email delivery is not available yet. Configure outbound mail on the server, then try again.'
        );
        return;
      }
      const res = await requestOtp(email.trim(), undefined, password);
      if (!res.success) {
        setError(friendlyError(res.message));
        return;
      }
      setInfo(`We sent a 6-digit code to ${email.trim()}. Enter it below to continue.`);
      setStep('otp');
    } finally {
      setSubmitting(false);
    }
  };

  const handleVerify = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    setSubmitting(true);
    try {
      const res = await verifyOtp(email.trim(), code.trim());
      if (!res.success) setError(friendlyError(res.message || 'Invalid verification code'));
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className="auth-page-wrapper">
      <div className="auth-page-card">
        <div className="auth-page-brand">
          <AutoCaseLogo size={48} dark className="auth-logo-mark" />
          <h1>
            Auto<span className="brand-case">Case</span>
          </h1>
          <p className="auth-page-tagline">
            Email and password, then a one-time code. New accounts are created after verification.
          </p>
        </div>

        {error && (
          <div className="auth-error-alert">
            <span>{error}</span>
          </div>
        )}
        {info && !error && (
          <div className="auth-info-alert">
            <span>{info}</span>
          </div>
        )}

        {step === 'credentials' ? (
          <form onSubmit={handleRequestCode} className="auth-form">
            <div className="form-group">
              <label>Email address</label>
              <div className="input-with-icon">
                <Mail size={18} className="input-icon" />
                <input
                  type="email"
                  required
                  placeholder="you@gmail.com"
                  value={email}
                  onChange={(e) => setEmail(e.target.value)}
                  autoComplete="email"
                />
              </div>
            </div>

            <div className="form-group">
              <label>Password</label>
              <div className="input-with-icon">
                <Lock size={18} className="input-icon" />
                <input
                  type="password"
                  required
                  minLength={8}
                  placeholder="At least 8 characters"
                  value={password}
                  onChange={(e) => setPassword(e.target.value)}
                  autoComplete="current-password"
                />
              </div>
            </div>

            <button type="submit" className="btn-primary auth-submit-btn" disabled={submitting}>
              <span>{submitting ? 'Sending code…' : 'Continue to verification'}</span>
              <ArrowRight size={16} />
            </button>
          </form>
        ) : (
          <form onSubmit={handleVerify} className="auth-form">
            <p className="auth-otp-hint">
              Enter the 6-digit code sent to <strong>{email}</strong>
            </p>
            <div className="form-group">
              <label>Verification code</label>
              <div className="input-with-icon">
                <KeyRound size={18} className="input-icon" />
                <input
                  type="text"
                  inputMode="numeric"
                  pattern="[0-9]*"
                  required
                  maxLength={8}
                  placeholder="123456"
                  value={code}
                  onChange={(e) => setCode(e.target.value.replace(/\s/g, ''))}
                  autoComplete="one-time-code"
                  autoFocus
                />
              </div>
            </div>

            <button type="submit" className="btn-primary auth-submit-btn" disabled={submitting}>
              <span>{submitting ? 'Verifying…' : 'Verify & continue'}</span>
              <ArrowRight size={16} />
            </button>

            <button
              type="button"
              className="btn-secondary auth-submit-btn"
              onClick={() => {
                setStep('credentials');
                setCode('');
                setError(null);
                setInfo(null);
              }}
            >
              <ArrowLeft size={16} />
              <span>Back</span>
            </button>
          </form>
        )}

        <div className="auth-oauth-block">
          <div className="quick-login-divider">
            <span>Or</span>
          </div>
          {microsoftLive && microsoftLoginUrl ? (
            <a className="btn-microsoft-auth" href={microsoftLoginUrl}>
              <svg width="18" height="18" viewBox="0 0 21 21" aria-hidden>
                <rect x="1" y="1" width="9" height="9" fill="#f25022" />
                <rect x="11" y="1" width="9" height="9" fill="#7fba00" />
                <rect x="1" y="11" width="9" height="9" fill="#00a4ef" />
                <rect x="11" y="11" width="9" height="9" fill="#ffb900" />
              </svg>
              Continue with Microsoft
            </a>
          ) : (
            <button
              type="button"
              className="btn-microsoft-auth"
              onClick={() =>
                setError(
                  'Microsoft sign-in is allowed, but it is not enabled on this server yet. Use email and password above.'
                )
              }
            >
              <svg width="18" height="18" viewBox="0 0 21 21" aria-hidden>
                <rect x="1" y="1" width="9" height="9" fill="#f25022" />
                <rect x="11" y="1" width="9" height="9" fill="#7fba00" />
                <rect x="1" y="11" width="9" height="9" fill="#00a4ef" />
                <rect x="11" y="11" width="9" height="9" fill="#ffb900" />
              </svg>
              Continue with Microsoft
            </button>
          )}
        </div>

        <div className="auth-security-notice">
          <span>Same steps for sign-in and new accounts</span>
        </div>
      </div>
    </div>
  );
};
