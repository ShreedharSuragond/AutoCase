import React, { useEffect, useState } from 'react';
import { useAuth } from '../context/AuthContext';
import { X, Mail, KeyRound, ArrowRight, ArrowLeft, Lock } from 'lucide-react';

/** Same unified path as AuthPage: email + password → OTP (sign-in or create). */
export const AuthModal: React.FC = () => {
  const { isAuthModalOpen, closeAuthModal, requestOtp, verifyOtp } = useAuth();
  const [step, setStep] = useState<'credentials' | 'otp'>('credentials');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [code, setCode] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [info, setInfo] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const [emailLive, setEmailLive] = useState(false);
  const [microsoftLive, setMicrosoftLive] = useState(false);
  const [microsoftLoginUrl, setMicrosoftLoginUrl] = useState('');

  useEffect(() => {
    if (!isAuthModalOpen) return;
    (async () => {
      try {
        const res = await fetch('/api/public/status');
        const json = await res.json();
        if (json?.success && json.data) {
          setEmailLive(Boolean(json.data.emailLive));
          const msLive = Boolean(json.data.microsoftLive || json.data.ssoLive);
          const msUrl = String(json.data.microsoftLoginUrl || json.data.ssoLoginUrl || '');
          setMicrosoftLive(msLive && Boolean(msUrl));
          setMicrosoftLoginUrl(msUrl);
        }
      } catch {
        /* ignore */
      }
    })();
  }, [isAuthModalOpen]);

  if (!isAuthModalOpen) return null;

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
            ? 'Email delivery is not available yet. Use Microsoft below, or try again after mail is configured.'
            : 'Email delivery is not available yet. Configure outbound mail on the server, then try again.'
        );
        return;
      }
      const res = await requestOtp(email.trim(), undefined, password);
      if (!res.success) {
        setError(res.message || 'Could not send verification code');
        return;
      }
      setInfo(res.message || 'Verification code sent — check your inbox');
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
      if (!res.success) setError(res.message || 'Invalid verification code');
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className="modal-backdrop">
      <div className="modal-container auth-modal">
        <button className="modal-close-btn" onClick={closeAuthModal} aria-label="Close">
          <X size={20} />
        </button>

        <div className="auth-header">
          <h2>Continue with AutoCase</h2>
          <p className="auth-subtitle">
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
              <label>Email</label>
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
              <span>{submitting ? 'Sending…' : 'Continue to verification'}</span>
              <ArrowRight size={16} />
            </button>
            {microsoftLive && microsoftLoginUrl && (
              <>
                <div className="auth-or-divider">
                  <span>OR</span>
                </div>
                <a className="btn-secondary auth-submit-btn" href={microsoftLoginUrl}>
                  Continue with Microsoft
                </a>
              </>
            )}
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
                  required
                  maxLength={8}
                  placeholder="123456"
                  value={code}
                  onChange={(e) => setCode(e.target.value.replace(/\s/g, ''))}
                  autoComplete="one-time-code"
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
      </div>
    </div>
  );
};
