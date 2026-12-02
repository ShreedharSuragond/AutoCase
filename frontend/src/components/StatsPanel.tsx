import React from 'react';
import type { UserAnalytics, DashboardStats } from '../types';
import { BackToHome } from './BackToHome';

interface StatsPanelProps {
  analytics: UserAnalytics | null;
  stats: DashboardStats;
  onBackHome?: () => void;
  onCreateAutomation?: () => void;
}

export const StatsPanel: React.FC<StatsPanelProps> = ({
  analytics,
  stats,
  onBackHome,
  onCreateAutomation,
}) => {
  const cards = analytics
    ? [
        { value: analytics.scenariosGenerated, label: 'Test scenarios created' },
        { value: analytics.codeFilesGenerated, label: 'Test files generated' },
        { value: analytics.validationPassed, label: 'Validations passed' },
        { value: analytics.validationFailed, label: 'Validations failed' },
        { value: analytics.mergeRequestsDelivered, label: 'Pull requests delivered' },
        { value: analytics.pendingReviews, label: 'Pending review' },
        { value: analytics.projects, label: 'Projects' },
        { value: `~${analytics.estimatedMinutesSaved}m`, label: 'Estimated time saved' },
      ]
    : [
        { value: stats.totalProjects, label: 'Projects' },
        { value: stats.testsGenerated, label: 'Tests generated' },
        { value: stats.successfulRuns, label: 'Successful runs' },
        { value: stats.pendingReviews, label: 'Pending review' },
      ];

  return (
    <div className="tab-placeholder-view">
      {onBackHome && <BackToHome onBack={onBackHome} />}
      <h2>My statistics</h2>
      <p>
        A summary of your AutoCase work. Generated tests, validation results, and deliveries are
        tracked separately so you can see progress clearly.
      </p>

      <div className="projects-grid-view">
        {cards.map((c) => (
          <div key={c.label} className="placeholder-card">
            <h3>{c.value}</h3>
            <p>{c.label}</p>
          </div>
        ))}
      </div>

      {!analytics && (
        <div className="placeholder-card" style={{ marginTop: 16 }}>
          <p className="text-muted">
            Detailed analytics will appear after you create and deliver automations.
          </p>
          {onCreateAutomation && (
            <button className="btn-primary-sm" type="button" onClick={onCreateAutomation}>
              Create Automation
            </button>
          )}
        </div>
      )}

      {analytics && analytics.scenariosGenerated === 0 && (
        <div className="placeholder-card" style={{ marginTop: 16 }}>
          <h3>Get started</h3>
          <p className="text-muted">
            You have not generated tests yet. Open Create Automation to produce your first scenarios.
          </p>
          {onCreateAutomation && (
            <button className="btn-primary-sm" type="button" onClick={onCreateAutomation}>
              Create Automation
            </button>
          )}
        </div>
      )}
    </div>
  );
};
