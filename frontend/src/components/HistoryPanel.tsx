import React, { useEffect, useState } from 'react';
import type { GenerationDetail } from '../types';
import { BackToHome } from './BackToHome';

interface HistoryPanelProps {
  onOpenWizard: () => void;
  onResumeGeneration: (generationId: string) => void;
  onBackHome?: () => void;
}

function statusLabel(status?: string) {
  switch ((status || '').toUpperCase()) {
    case 'DRAFT':
    case 'ANALYZING':
      return 'In progress';
    case 'SCENARIOS_READY':
    case 'APPROVED':
      return 'Scenarios ready';
    case 'CODE_GENERATED':
      return 'Code generated';
    case 'VALIDATED':
      return 'Validated';
    case 'VALIDATION_FAILED':
      return 'Validation failed';
    case 'DELIVERED':
      return 'Delivered';
    default:
      return status || 'Unknown';
  }
}

export const HistoryPanel: React.FC<HistoryPanelProps> = ({
  onOpenWizard,
  onResumeGeneration,
  onBackHome,
}) => {
  const [items, setItems] = useState<GenerationDetail[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    (async () => {
      setLoading(true);
      try {
        const res = await fetch('/api/generations', { credentials: 'include' });
        const json = await res.json();
        if (json.success && Array.isArray(json.data)) {
          setItems(json.data);
        } else {
          setError(json.message || 'Failed to load history');
        }
      } catch {
        setError('Cannot reach backend');
      } finally {
        setLoading(false);
      }
    })();
  }, []);

  return (
    <div className="tab-placeholder-view">
      {onBackHome && <BackToHome onBack={onBackHome} />}
      <h2>Generation history</h2>
      <p>Open a past run to continue where you left off, or start a new automation.</p>
      {error && <p className="delivery-error">{error}</p>}
      {loading && <p className="text-muted">Loading history…</p>}
      <div className="audit-table-simple">
        {items.map((g) => (
          <div key={g.id} className="audit-row history-row">
            <div className="history-row-main">
              <span className="audit-time">{g.jiraTicketId || '—'}</span>
              <strong className="audit-title">{g.title || 'Untitled generation'}</strong>
              <span className="audit-status">{statusLabel(g.status)}</span>
              <span className="text-muted">
                {g.scenarios?.length ?? 0} scenarios · {g.projectKey || '—'}
              </span>
            </div>
            <button
              type="button"
              className="btn-primary-sm"
              onClick={() => onResumeGeneration(g.id)}
            >
              {g.status === 'DELIVERED' ? 'View' : 'Resume'}
            </button>
          </div>
        ))}
        {items.length === 0 && !error && !loading && (
          <div className="placeholder-card">
            <p>No generations yet.</p>
            <button className="btn-primary-sm" onClick={onOpenWizard}>
              Create Automation
            </button>
          </div>
        )}
      </div>
    </div>
  );
};
