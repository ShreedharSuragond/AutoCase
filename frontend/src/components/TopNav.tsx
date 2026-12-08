import React, { useState } from 'react';
import { Search, Bell, HelpCircle, LogOut, LogIn, User as UserIcon, Home } from 'lucide-react';
import { useAuth } from '../context/AuthContext';

interface TopNavProps {
  onToggleNotifications: () => void;
  unreadNotificationsCount: number;
  onToggleSidebar?: () => void;
  onOpenHelp?: () => void;
  onGoHome?: () => void;
  showHomeButton?: boolean;
  searchQuery?: string;
  onSearchChange?: (value: string) => void;
  aiLive?: boolean;
}

export const TopNav: React.FC<TopNavProps> = ({
  onToggleNotifications,
  unreadNotificationsCount,
  onToggleSidebar,
  onOpenHelp,
  onGoHome,
  showHomeButton = false,
  searchQuery = '',
  onSearchChange,
  aiLive = false,
}) => {
  const { user, openAuthModal, logout } = useAuth();
  const [profileDropdownOpen, setProfileDropdownOpen] = useState(false);

  const getInitials = (name?: string) => {
    if (!name) return 'AS';
    return name
      .split(' ')
      .map((n) => n[0])
      .slice(0, 2)
      .join('')
      .toUpperCase();
  };

  return (
    <header className="app-topnav">
      <button
        className="icon-btn mobile-menu-btn"
        onClick={onToggleSidebar}
        aria-label="Toggle sidebar"
        type="button"
        title="Toggle sidebar"
      >
        <span className="hamburger-lines" />
      </button>

      {showHomeButton && (
        <button
          type="button"
          className="topnav-home-btn"
          onClick={onGoHome}
          aria-label="Back to Home"
          title="Back to Home"
        >
          <Home size={16} />
          <span>Home</span>
        </button>
      )}

      <div className="search-bar-container">
        <Search size={16} className="search-icon" />
        <input
          type="text"
          placeholder="Search projects, tickets, or automations…"
          className="search-input"
          value={searchQuery}
          onChange={(e) => onSearchChange?.(e.target.value)}
        />
      </div>

      <div className="topnav-actions">
        <span
          className={`ai-status-pill ${aiLive ? 'live' : 'stub'}`}
          title={
            aiLive
              ? 'OpenAI is configured — wizard uses live model generation'
              : 'No OpenAI key on this server — wizard uses template STUB cases. Set AUTOCASE_AI_PROVIDER=openai and AUTOCASE_AI_API_KEY.'
          }
        >
          AI {aiLive ? 'Live' : 'Stub'}
        </span>
        <button
          className="icon-btn notification-btn"
          onClick={onToggleNotifications}
          aria-label="Notifications"
        >
          <Bell size={18} />
          {unreadNotificationsCount > 0 && (
            <span className="notification-badge">{unreadNotificationsCount}</span>
          )}
        </button>

        <button
          className="icon-btn help-btn"
          aria-label="How AutoCase works"
          title="How AutoCase works"
          type="button"
          onClick={onOpenHelp}
        >
          <HelpCircle size={18} />
        </button>

        <div className="user-profile-relative">
          {user ? (
            <button
              className="user-profile-btn"
              onClick={() => setProfileDropdownOpen(!profileDropdownOpen)}
            >
              <div className="user-avatar-circle">{getInitials(user.fullName)}</div>
              <span className="user-profile-name">{user.fullName}</span>
            </button>
          ) : (
            <button className="btn-secondary-sm" onClick={openAuthModal}>
              <LogIn size={15} />
              <span>Sign In</span>
            </button>
          )}

          {profileDropdownOpen && user && (
            <div className="profile-dropdown-menu">
              <div className="dropdown-user-header">
                <strong>{user.fullName}</strong>
                <span className="dropdown-email">{user.email}</span>
                <span className="dropdown-team-badge">{user.team}</span>
                <span className="dropdown-role-chip">{user.roles[0]?.replace('ROLE_', '')}</span>
              </div>
              <div className="dropdown-divider"></div>
              <button
                className="dropdown-item"
                onClick={() => {
                  setProfileDropdownOpen(false);
                  openAuthModal();
                }}
              >
                <UserIcon size={14} />
                <span>Switch Account</span>
              </button>
              <button
                className="dropdown-item text-danger"
                onClick={() => {
                  setProfileDropdownOpen(false);
                  logout();
                }}
              >
                <LogOut size={14} />
                <span>Sign Out</span>
              </button>
            </div>
          )}
        </div>
      </div>
    </header>
  );
};
