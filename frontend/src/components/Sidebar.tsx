import React, { useState } from 'react';
import {
  Home,
  PlusCircle,
  FolderKanban,
  GitBranch,
  History,
  BarChart2,
  Settings,
  Video,
  ChevronDown,
  ChevronRight,
  Shield,
  Users,
  ScrollText,
  Building2,
  X,
} from 'lucide-react';
import { AutoCaseLogo } from './AutoCaseLogo';

interface SidebarProps {
  currentTab: string;
  onSelectTab: (tab: string) => void;
  onCreateAutomation: () => void;
  onClose?: () => void;
  userName?: string;
  userTeam?: string;
  isAdmin?: boolean;
}

export const Sidebar: React.FC<SidebarProps> = ({
  currentTab,
  onSelectTab,
  onCreateAutomation,
  onClose,
  userName = 'User',
  userTeam = 'Workspace',
  isAdmin = false,
}) => {
  const [integrationsOpen, setIntegrationsOpen] = useState(true);
  const [adminOpen, setAdminOpen] = useState(true);
  const initials =
    userName
      .split(' ')
      .filter(Boolean)
      .slice(0, 2)
      .map((p) => p[0]?.toUpperCase() ?? '')
      .join('') || 'AC';

  return (
    <aside className="app-sidebar">
      <div className="sidebar-brand">
        <AutoCaseLogo size={34} withWordmark />
        <button
          type="button"
          className="sidebar-close-btn"
          aria-label="Close sidebar"
          onClick={onClose}
        >
          <X size={18} />
        </button>
      </div>

      <nav className="sidebar-nav">
        <button
          className={`nav-item ${currentTab === 'home' ? 'active' : ''}`}
          onClick={() => onSelectTab('home')}
        >
          <Home size={18} className="nav-icon" />
          <span>Home</span>
        </button>

        <button className="nav-item create-automation-nav" onClick={onCreateAutomation}>
          <PlusCircle size={18} className="nav-icon text-accent" />
          <span>Create Automation</span>
        </button>

        <button
          className={`nav-item ${currentTab === 'projects' ? 'active' : ''}`}
          onClick={() => onSelectTab('projects')}
        >
          <FolderKanban size={18} className="nav-icon" />
          <span>Projects</span>
        </button>

        <div className="nav-group">
          <button
            className="nav-item nav-group-header"
            onClick={() => setIntegrationsOpen(!integrationsOpen)}
          >
            <div className="nav-item-left">
              <GitBranch size={18} className="nav-icon" />
              <span>Integrations</span>
            </div>
            {integrationsOpen ? <ChevronDown size={14} /> : <ChevronRight size={14} />}
          </button>

          {integrationsOpen && (
            <div className="nav-subitems">
              <button
                className={`nav-subitem ${currentTab === 'integrations' ? 'active' : ''}`}
                onClick={() => onSelectTab('integrations')}
              >
                <span>All</span>
              </button>
              <button
                className={`nav-subitem ${currentTab === 'integrations-jira' ? 'active' : ''}`}
                onClick={() => onSelectTab('integrations-jira')}
              >
                <span className="integration-icon jira-icon">◆</span>
                <span>Jira</span>
              </button>
              <button
                className={`nav-subitem ${currentTab === 'integrations-gitlab' ? 'active' : ''}`}
                onClick={() => onSelectTab('integrations-gitlab')}
              >
                <span className="integration-icon gitlab-icon">🦊</span>
                <span>GitLab</span>
              </button>
              <button
                className={`nav-subitem ${currentTab === 'integrations-github' ? 'active' : ''}`}
                onClick={() => onSelectTab('integrations-github')}
              >
                <span className="integration-icon" style={{ color: '#24292f' }}>⌥</span>
                <span>GitHub</span>
              </button>
            </div>
          )}
        </div>

        <button
          className={`nav-item ${currentTab === 'playwright' ? 'active' : ''}`}
          onClick={() => onSelectTab('playwright')}
        >
          <Video size={18} className="nav-icon" />
          <span>Playwright Recorder</span>
        </button>

        <button
          className={`nav-item ${currentTab === 'history' ? 'active' : ''}`}
          onClick={() => onSelectTab('history')}
        >
          <History size={18} className="nav-icon" />
          <span>History</span>
        </button>

        <button
          className={`nav-item ${currentTab === 'reports' ? 'active' : ''}`}
          onClick={() => onSelectTab('reports')}
        >
          <BarChart2 size={18} className="nav-icon" />
          <span>My stats</span>
        </button>

        <button
          className={`nav-item ${currentTab === 'settings' ? 'active' : ''}`}
          onClick={() => onSelectTab('settings')}
        >
          <Settings size={18} className="nav-icon" />
          <span>Settings</span>
        </button>

        {isAdmin && (
          <div className="nav-group" style={{ marginTop: 12 }}>
            <button className="nav-item nav-group-header" onClick={() => setAdminOpen(!adminOpen)}>
              <div className="nav-item-left">
                <Shield size={18} className="nav-icon" />
                <span>Admin</span>
              </div>
              {adminOpen ? <ChevronDown size={14} /> : <ChevronRight size={14} />}
            </button>
            {adminOpen && (
              <div className="nav-subitems">
                <button
                  className={`nav-subitem ${currentTab === 'admin-overview' ? 'active' : ''}`}
                  onClick={() => onSelectTab('admin-overview')}
                >
                  <Building2 size={14} />
                  <span>Overview</span>
                </button>
                <button
                  className={`nav-subitem ${currentTab === 'admin-users' ? 'active' : ''}`}
                  onClick={() => onSelectTab('admin-users')}
                >
                  <Users size={14} />
                  <span>Users</span>
                </button>
                <button
                  className={`nav-subitem ${currentTab === 'admin-roles' ? 'active' : ''}`}
                  onClick={() => onSelectTab('admin-roles')}
                >
                  <span>Roles</span>
                </button>
                <button
                  className={`nav-subitem ${currentTab === 'admin-analytics' ? 'active' : ''}`}
                  onClick={() => onSelectTab('admin-analytics')}
                >
                  <BarChart2 size={14} />
                  <span>Org Analytics</span>
                </button>
                <button
                  className={`nav-subitem ${currentTab === 'admin-audit' ? 'active' : ''}`}
                  onClick={() => onSelectTab('admin-audit')}
                >
                  <ScrollText size={14} />
                  <span>Audit Logs</span>
                </button>
                <button
                  className={`nav-subitem ${currentTab === 'admin-settings' ? 'active' : ''}`}
                  onClick={() => onSelectTab('admin-settings')}
                >
                  <Settings size={14} />
                  <span>System</span>
                </button>
              </div>
            )}
          </div>
        )}
      </nav>

      <div className="sidebar-footer">
        <div className="sidebar-user-pill">
          <div className="user-avatar-sm">{initials}</div>
          <div className="user-info-sm">
            <span className="user-name-text">{userName}</span>
            <span className="user-role-text">{userTeam}</span>
          </div>
        </div>
      </div>
    </aside>
  );
};
