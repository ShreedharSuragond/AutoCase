import React from 'react';
import {
  FileText,
  Image,
  Video,
  FileCheck2,
  Braces,
  Plus,
  Ticket,
  GitBranch,
} from 'lucide-react';

interface InstructionSourceSelectorProps {
  selectedSources: string[];
  onToggleSource: (sourceId: string) => void;
  onCreateAutomation: () => void;
}

const sources = [
  {
    id: 'jira',
    label: 'Jira Ticket',
    hint: 'User story or ticket',
    icon: Ticket,
    tone: 'jira',
  },
  {
    id: 'gitlab',
    label: 'GitLab Issue',
    hint: 'Issue description',
    icon: GitBranch,
    tone: 'gitlab',
  },
  {
    id: 'manual',
    label: 'Written requirement',
    hint: 'Type your notes',
    icon: FileText,
    tone: 'slate',
  },
  {
    id: 'screenshot',
    label: 'Screenshot',
    hint: 'UI image',
    icon: Image,
    tone: 'sky',
  },
  {
    id: 'video',
    label: 'Video recording',
    hint: 'Recorded workflow',
    icon: Video,
    tone: 'rose',
  },
  {
    id: 'existing-tests',
    label: 'Existing test cases',
    hint: 'CSV or spreadsheet',
    icon: FileCheck2,
    tone: 'teal',
  },
  {
    id: 'api-doc',
    label: 'API documentation',
    hint: 'Endpoints / OpenAPI',
    icon: Braces,
    tone: 'navy',
  },
] as const;

export const InstructionSourceSelector: React.FC<InstructionSourceSelectorProps> = ({
  selectedSources,
  onToggleSource,
  onCreateAutomation,
}) => {
  return (
    <div className="instruction-section">
      <div className="section-header-flex">
        <div>
          <h2 className="section-title">Create new automated tests</h2>
          <p className="section-description">
            Choose one or more sources for your requirements, then click Create Automation. Generated
            tests are sent to your test repository after you review them.
          </p>
        </div>
        <button className="btn-create-automation-main" onClick={onCreateAutomation}>
          <Plus size={18} strokeWidth={2.25} />
          <span>Create Automation</span>
        </button>
      </div>

      <div className="sources-container">
        <label className="sources-label">Requirement sources</label>
        <div className="sources-grid">
          {sources.map((src) => {
            const isSelected = selectedSources.includes(src.id);
            const Icon = src.icon;
            return (
              <button
                key={src.id}
                type="button"
                className={`source-card tone-${src.tone} ${isSelected ? 'selected' : ''}`}
                onClick={() => onToggleSource(src.id)}
                aria-pressed={isSelected}
              >
                <span className={`source-icon-wrap tone-${src.tone}`}>
                  <Icon size={18} strokeWidth={2} />
                </span>
                <span className="source-card-label">{src.label}</span>
                <span className="source-card-hint">{src.hint}</span>
                {isSelected && <span className="source-selected-dot" aria-hidden />}
              </button>
            );
          })}
        </div>
      </div>
    </div>
  );
};
