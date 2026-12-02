import React from 'react';
import { ClipboardList, Sparkles, Code2, CheckCircle, GitPullRequest, ArrowRight } from 'lucide-react';

export const HowItWorksFlow: React.FC = () => {
  const steps = [
    {
      title: '1. Requirements',
      subtitle: 'Tickets, notes, or screenshots',
      icon: <ClipboardList size={18} className="step-icon text-indigo" />,
    },
    {
      title: '2. Test scenarios',
      subtitle: 'AI drafts what to test',
      icon: <Sparkles size={18} className="step-icon text-purple" />,
    },
    {
      title: '3. Test code',
      subtitle: 'Ready for your framework',
      icon: <Code2 size={18} className="step-icon text-blue" />,
    },
    {
      title: '4. Review',
      subtitle: 'Check before sending',
      icon: <CheckCircle size={18} className="step-icon text-teal" />,
    },
    {
      title: '5. Deliver',
      subtitle: 'Open a pull request',
      icon: <GitPullRequest size={18} className="step-icon text-violet" />,
    },
  ];

  return (
    <div className="how-it-works-card">
      <div className="how-it-works-intro">
        <div className="how-it-works-label">How it works</div>
        <p className="how-it-works-blurb">
          Follow five clear steps: start with requirements, finish with a pull request to your test repository.
        </p>
      </div>
      <div className="how-it-works-steps">
        {steps.map((step, idx) => (
          <React.Fragment key={step.title}>
            <div className="flow-step-item">
              <div className="flow-step-icon-box">{step.icon}</div>
              <div className="flow-step-texts">
                <span className="flow-step-title">{step.title}</span>
                <span className="flow-step-subtitle">{step.subtitle}</span>
              </div>
            </div>
            {idx < steps.length - 1 && (
              <div className="flow-step-arrow" aria-hidden>
                <ArrowRight size={14} />
              </div>
            )}
          </React.Fragment>
        ))}
      </div>
    </div>
  );
};
