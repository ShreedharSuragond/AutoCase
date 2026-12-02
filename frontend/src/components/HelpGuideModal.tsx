import React, { useEffect } from 'react';
import { X, GitBranch, Sparkles, CheckCircle2, GitPullRequest, FolderKanban } from 'lucide-react';

interface HelpGuideModalProps {
  isOpen: boolean;
  onClose: () => void;
}

export const HelpGuideModal: React.FC<HelpGuideModalProps> = ({ isOpen, onClose }) => {
  useEffect(() => {
    if (!isOpen) return;
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') onClose();
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [isOpen, onClose]);

  if (!isOpen) return null;

  return (
    <div className="help-backdrop" onClick={onClose} role="presentation">
      <div
        className="help-modal"
        role="dialog"
        aria-modal="true"
        aria-labelledby="help-guide-title"
        onClick={(e) => e.stopPropagation()}
      >
        <div className="help-modal-header">
          <div>
            <h2 id="help-guide-title">How to use AutoCase</h2>
            <p className="text-muted">
              AutoCase helps you create automated tests from requirements and send them to your test
              repository. Your application code stays in one repository; generated tests go only to the
              test repository.
            </p>
          </div>
          <button type="button" className="icon-btn" aria-label="Close help" onClick={onClose}>
            <X size={18} />
          </button>
        </div>

        <div className="help-modal-body">
          <section className="help-step">
            <div className="help-step-icon">
              <FolderKanban size={18} />
            </div>
            <div>
              <h3>1. Set up a project</h3>
              <p>
                Open <strong>Projects</strong> and link two repositories: the <strong>application</strong>{' '}
                you want to test, and the <strong>test automation</strong> repository where code will be
                written.
              </p>
            </div>
          </section>

          <section className="help-step">
            <div className="help-step-icon">
              <Sparkles size={18} />
            </div>
            <div>
              <h3>2. Start Create Automation</h3>
              <p>
                On Home, choose where your requirements come from (Jira, Git issue, notes, screenshot, and
                more). Click <strong>Create Automation</strong> to begin the guided workflow.
              </p>
            </div>
          </section>

          <section className="help-step">
            <div className="help-step-icon">
              <GitBranch size={18} />
            </div>
            <div>
              <h3>3. Optional: use a recent code change</h3>
              <p>
                You can analyze the latest commit on the application repository, or use{' '}
                <strong>Try sample change</strong> on a project. AutoCase uses that change as extra context
                for the tests.
              </p>
            </div>
          </section>

          <section className="help-step">
            <div className="help-step-icon">
              <CheckCircle2 size={18} />
            </div>
            <div>
              <h3>4. Review scenarios and code</h3>
              <p>
                Approve the proposed test scenarios, generate automation code for your framework, then run
                validation checks before anything is sent to Git.
              </p>
            </div>
          </section>

          <section className="help-step">
            <div className="help-step-icon">
              <GitPullRequest size={18} />
            </div>
            <div>
              <h3>5. Deliver to the test repository</h3>
              <p>
                When you click Deliver, AutoCase opens a branch and pull request on the{' '}
                <strong>test automation repository only</strong> — never on the application repository.
              </p>
            </div>
          </section>

          <div className="help-tip-box">
            <strong>Tip:</strong> Use <strong>Projects</strong> to manage repositories,{' '}
            <strong>History</strong> to reopen past runs, and <strong>?</strong> in the top bar anytime you
            need this guide.
          </div>
        </div>

        <div className="help-modal-footer">
          <button type="button" className="btn-primary-sm" onClick={onClose}>
            Got it
          </button>
        </div>
      </div>
    </div>
  );
};
