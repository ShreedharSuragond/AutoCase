import React, { useEffect, useState } from 'react';
import { useAuth } from '../context/AuthContext';
import { BackToHome } from './BackToHome';

interface Prefs {
  generationEvents: boolean;
  validationEvents: boolean;
  deliveryEvents: boolean;
  reviewEvents: boolean;
  emailEnabled: boolean;
}

interface SettingsPanelProps {
  onBackHome?: () => void;
}

export const SettingsPanel: React.FC<SettingsPanelProps> = ({ onBackHome }) => {
  const { user } = useAuth();
  const [prefs, setPrefs] = useState<Prefs | null>(null);
  const [message, setMessage] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    (async () => {
      const res = await fetch('/api/notification-preferences', { credentials: 'include' });
      const json = await res.json().catch(() => null);
      if (json?.success && json.data) setPrefs(json.data);
    })();
  }, []);

  const save = async () => {
    if (!prefs) return;
    setSaving(true);
    setMessage(null);
    const res = await fetch('/api/notification-preferences', {
      method: 'PUT',
      credentials: 'include',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(prefs),
    });
    const json = await res.json().catch(() => null);
    setSaving(false);
    setMessage(json?.message || (res.ok ? 'Saved' : 'Save failed'));
  };

  const toggle = (key: keyof Prefs) => {
    if (!prefs) return;
    setPrefs({ ...prefs, [key]: !prefs[key] });
  };

  return (
    <div className="tab-placeholder-view">
      {onBackHome && <BackToHome onBack={onBackHome} />}
      <h2>Platform & Notification Settings</h2>
      <div className="placeholder-card">
        <h3>Profile</h3>
        <p>
          Signed in as: <strong>{user?.fullName}</strong> ({user?.email})
        </p>
        <p>
          Team: <strong>{user?.team}</strong> | Role: <strong>{user?.roles?.join(', ')}</strong>
        </p>
      </div>

      <div className="placeholder-card" style={{ marginTop: 16 }}>
        <h3>In-app notification preferences</h3>
        {!prefs ? (
          <p className="text-muted">Loading…</p>
        ) : (
          <div className="prefs-list">
            {(
              [
                ['generationEvents', 'Generation completed / failed'],
                ['validationEvents', 'Validation results'],
                ['deliveryEvents', 'Git delivery / MR created'],
                ['reviewEvents', 'Review requested / approved'],
                ['emailEnabled', 'Also send matching events by email (requires mail configured)'],
              ] as [keyof Prefs, string][]
            ).map(([key, label]) => (
              <label key={key} className="pref-row">
                <input type="checkbox" checked={prefs[key]} onChange={() => toggle(key)} />
                <span>{label}</span>
              </label>
            ))}
            <button className="btn-primary-sm" onClick={save} disabled={saving} style={{ marginTop: 12 }}>
              {saving ? 'Saving…' : 'Save preferences'}
            </button>
            {message && <p className="text-muted">{message}</p>}
          </div>
        )}
      </div>
    </div>
  );
};
