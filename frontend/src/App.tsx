import React, { useState, useEffect } from 'react';
import { AuthProvider, useAuth } from './context/AuthContext';
import { AuthPage } from './components/AuthPage';
import { AuthModal } from './components/AuthModal';
import { AccessPendingScreen } from './components/AccessPendingScreen';
import { Sidebar } from './components/Sidebar';
import { TopNav } from './components/TopNav';
import { HeroBanner } from './components/HeroBanner';
import { InstructionSourceSelector } from './components/InstructionSourceSelector';
import { HowItWorksFlow } from './components/HowItWorksFlow';
import { DashboardBottomCards } from './components/DashboardBottomCards';
import { AutomationWizardModal } from './components/AutomationWizardModal';
import { NotificationDrawer } from './components/NotificationDrawer';
import { AdminPanel } from './components/AdminPanel';
import { IntegrationsPanel } from './components/IntegrationsPanel';
import { SettingsPanel } from './components/SettingsPanel';
import { HistoryPanel } from './components/HistoryPanel';
import { ProjectsPanel } from './components/ProjectsPanel';
import { PlaywrightRecorderPanel } from './components/PlaywrightRecorderPanel';
import { PlaywrightRecorderSession } from './components/PlaywrightRecorderSession';
import { StatsPanel } from './components/StatsPanel';
import { AutoCaseLogo } from './components/AutoCaseLogo';
import { HelpGuideModal } from './components/HelpGuideModal';
import type {
  DashboardStats,
  AppNotification,
  RecentProject,
  ProjectItem,
  UserAnalytics,
} from './types';
import './App.css';

function normalizeNotification(raw: Record<string, unknown>): AppNotification {
  return {
    id: String(raw.id),
    title: String(raw.title ?? ''),
    message: String(raw.message ?? ''),
    type: (raw.type as AppNotification['type']) || 'INFO',
    isRead: Boolean(raw.isRead ?? raw.read),
    link: raw.link ? String(raw.link) : undefined,
    createdAt: String(raw.createdAt ?? ''),
  };
}

const initialEmptyStats: DashboardStats = {
  totalProjects: 0,
  testsGenerated: 0,
  successfulRuns: 0,
  pendingReviews: 0,
  recentProjects: [],
  recentActivities: [],
};

const ProtectedDashboard: React.FC = () => {
  const { user } = useAuth();
  const [currentTab, setCurrentTab] = useState('home');
  const [selectedSources, setSelectedSources] = useState<string[]>(['jira', 'screenshot']);
  const [stats, setStats] = useState<DashboardStats>(initialEmptyStats);
  const [isWizardOpen, setIsWizardOpen] = useState(false);
  const [resumeGenerationId, setResumeGenerationId] = useState<string | null>(null);
  const [isNotificationDrawerOpen, setIsNotificationDrawerOpen] = useState(false);
  const [notifications, setNotifications] = useState<AppNotification[]>([]);
  const [projects, setProjects] = useState<ProjectItem[]>([]);
  const [analytics, setAnalytics] = useState<UserAnalytics | null>(null);
  const [isDataLoading, setIsDataLoading] = useState(true);
  const [sidebarOpen, setSidebarOpen] = useState(
    () => typeof window !== 'undefined' && window.innerWidth > 900
  );
  const [helpOpen, setHelpOpen] = useState(false);
  const [searchQuery, setSearchQuery] = useState('');
  const [aiLive, setAiLive] = useState(false);
  const [aiMode, setAiMode] = useState('STUB');
  const [preferGithubImport, setPreferGithubImport] = useState(false);

  const isAdmin =
    !!user?.roles?.some((r) => r === 'ROLE_SUPER_ADMIN' || r === 'ROLE_ADMIN') ||
    !!user?.permissions?.includes('USER_ROLE_MANAGE');

  const loadData = async () => {
    setIsDataLoading(true);
    try {
      const res = await fetch('/api/dashboard/stats', { credentials: 'include' });
      if (res.ok) {
        const json = await res.json();
        if (json.success && json.data) setStats(json.data);
      }
    } catch (err) {
      console.error('Failed to load dashboard stats from DB:', err);
    }

    try {
      const resAi = await fetch('/api/ai/status', { credentials: 'include' });
      if (resAi.ok) {
        const json = await resAi.json();
        if (json.success && json.data) {
          setAiLive(Boolean(json.data.live));
          setAiMode(String(json.data.mode || 'STUB'));
        }
      }
    } catch {
      // ignore
    }

    try {
      const resProjects = await fetch('/api/projects', { credentials: 'include' });
      if (resProjects.ok) {
        const json = await resProjects.json();
        if (json.success && Array.isArray(json.data)) setProjects(json.data);
      }
    } catch (err) {
      console.error('Failed to load projects:', err);
    }

    try {
      const resAnalytics = await fetch('/api/analytics/me', { credentials: 'include' });
      if (resAnalytics.ok) {
        const json = await resAnalytics.json();
        if (json.success && json.data) setAnalytics(json.data);
      }
    } catch (err) {
      console.error('Failed to load analytics:', err);
    }

    try {
      const resNotif = await fetch('/api/notifications', { credentials: 'include' });
      if (resNotif.ok) {
        const jsonNotif = await resNotif.json();
        if (jsonNotif.success && Array.isArray(jsonNotif.data)) {
          setNotifications(jsonNotif.data.map((n: Record<string, unknown>) => normalizeNotification(n)));
        }
      }
    } catch (err) {
      console.error('Failed to load notifications from DB:', err);
    } finally {
      setIsDataLoading(false);
    }
  };

  useEffect(() => {
    loadData();
  }, []);

  useEffect(() => {
    const params = new URLSearchParams(window.location.search);
    if (params.get('github') === 'connected') {
      setCurrentTab('projects');
      setPreferGithubImport(true);
      window.history.replaceState({}, '', window.location.pathname);
    } else if (params.get('gitlab') === 'connected' || params.get('jira') === 'connected') {
      setCurrentTab(
        params.get('gitlab') === 'connected' ? 'integrations-gitlab' : 'integrations-jira'
      );
      window.history.replaceState({}, '', window.location.pathname);
    } else if (params.get('oauth') === 'error') {
      setCurrentTab('integrations');
    }
  }, []);

  const handleToggleSource = (sourceId: string) => {
    setSelectedSources((prev) =>
      prev.includes(sourceId) ? prev.filter((id) => id !== sourceId) : [...prev, sourceId]
    );
  };

  const handleMarkAsRead = async (id: string) => {
    try {
      await fetch(`/api/notifications/${id}/read`, {
        method: 'PATCH',
        credentials: 'include',
      });
      setNotifications((prev) => prev.map((n) => (n.id === id ? { ...n, isRead: true } : n)));
    } catch (err) {
      console.error('Failed to mark notification as read:', err);
    }
  };

  const resolvePendingUserId = async (
    pendingUserId?: string,
    requesterEmail?: string
  ): Promise<string> => {
    if (pendingUserId) return pendingUserId;
    if (!requesterEmail) {
      throw new Error('Missing user id for this access request. Open Admin → Users.');
    }
    const res = await fetch('/api/admin/users', { credentials: 'include' });
    const json = await res.json().catch(() => null);
    if (!res.ok || !json?.success || !Array.isArray(json.data)) {
      throw new Error(json?.message || 'Could not load users to approve');
    }
    const match = (json.data as Array<{ id: string; email?: string; status?: string }>).find(
      (u) =>
        u.email?.toLowerCase() === requesterEmail.toLowerCase() &&
        u.status === 'PENDING_APPROVAL'
    );
    if (!match?.id) {
      throw new Error('No pending user found for that email (maybe already decided).');
    }
    return match.id;
  };

  const handleAccessDecision = async (
    notificationId: string,
    decision: 'approve' | 'deny',
    pendingUserId?: string,
    requesterEmail?: string
  ) => {
    const userId = await resolvePendingUserId(pendingUserId, requesterEmail);
    const res = await fetch(`/api/admin/users/${userId}/${decision}`, {
      method: 'POST',
      credentials: 'include',
      headers: { 'Content-Type': 'application/json' },
      body: decision === 'approve' ? JSON.stringify({ role: 'ROLE_DEVELOPER_QA' }) : undefined,
    });
    const json = await res.json().catch(() => null);
    if (!res.ok || !json?.success) {
      throw new Error(json?.message || `Could not ${decision} access request`);
    }
    await handleMarkAsRead(notificationId);
    // Refresh notifications list so status stays consistent
    try {
      const resNotif = await fetch('/api/notifications', { credentials: 'include' });
      if (resNotif.ok) {
        const jsonNotif = await resNotif.json();
        if (jsonNotif.success && Array.isArray(jsonNotif.data)) {
          setNotifications(jsonNotif.data.map((n: Record<string, unknown>) => normalizeNotification(n)));
        }
      }
    } catch {
      /* ignore */
    }
  };

  const unreadCount = notifications.filter((n) => !n.isRead).length;
  const openWizard = () => {
    setResumeGenerationId(null);
    setIsWizardOpen(true);
  };

  const resumeGeneration = (generationId: string) => {
    setResumeGenerationId(generationId);
    setIsWizardOpen(true);
  };
  const q = searchQuery.trim().toLowerCase();
  const filteredStats: DashboardStats = {
    ...stats,
    recentProjects: q
      ? stats.recentProjects.filter(
          (p) =>
            p.name.toLowerCase().includes(q) ||
            p.ticketKey.toLowerCase().includes(q) ||
            p.framework.toLowerCase().includes(q)
        )
      : stats.recentProjects,
    recentActivities: q
      ? stats.recentActivities.filter(
          (a) =>
            a.title.toLowerCase().includes(q) ||
            a.ticketKey.toLowerCase().includes(q)
        )
      : stats.recentActivities,
  };

  const selectTab = (tab: string) => {
    setCurrentTab(tab);
    setSidebarOpen(false);
  };

  useEffect(() => {
    if (!sidebarOpen) return;
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') setSidebarOpen(false);
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [sidebarOpen]);

  return (
    <div className={`app-layout ${sidebarOpen ? 'sidebar-open' : ''}`}>
      {sidebarOpen && (
        <button
          className="sidebar-backdrop"
          aria-label="Close menu"
          type="button"
          onClick={() => setSidebarOpen(false)}
        />
      )}
      <Sidebar
        currentTab={currentTab}
        onSelectTab={selectTab}
        onCreateAutomation={() => {
          setSidebarOpen(false);
          openWizard();
        }}
        onClose={() => setSidebarOpen(false)}
        userName={user?.fullName}
        userTeam={user?.team}
        isAdmin={isAdmin}
      />

      <div className="app-main-canvas">
        <TopNav
          onToggleNotifications={() => setIsNotificationDrawerOpen(!isNotificationDrawerOpen)}
          unreadNotificationsCount={unreadCount}
          onToggleSidebar={() => setSidebarOpen((v) => !v)}
          onOpenHelp={() => setHelpOpen(true)}
          onGoHome={() => setCurrentTab('home')}
          showHomeButton={currentTab !== 'home'}
          searchQuery={searchQuery}
          onSearchChange={setSearchQuery}
          aiLive={aiLive}
        />

        <main className="app-body-container">
          {currentTab === 'home' && (
            <div className="dashboard-scrollable-content">
              <HeroBanner analytics={analytics} aiMode={aiMode} aiLive={aiLive} />
              <InstructionSourceSelector
                selectedSources={selectedSources}
                onToggleSource={handleToggleSource}
                onCreateAutomation={openWizard}
              />
              <HowItWorksFlow />
              {isDataLoading ? (
                <div className="loading-data-card">
                  <div className="spinner"></div>
                  <span>Loading your workspace…</span>
                </div>
              ) : (
                <DashboardBottomCards
                  stats={filteredStats}
                  onOpenProject={(_proj: RecentProject) => openWizard()}
                  onViewAllProjects={() => setCurrentTab('projects')}
                  onViewAllActivity={() => setIsNotificationDrawerOpen(true)}
                />
              )}
            </div>
          )}

          {currentTab === 'projects' && (
            <ProjectsPanel
              projects={projects}
              onRefresh={loadData}
              onCreateAutomation={openWizard}
              onBackHome={() => setCurrentTab('home')}
              preferGithubImport={preferGithubImport}
            />
          )}

          {currentTab === 'integrations' && (
            <IntegrationsPanel providerFilter="ALL" onBackHome={() => setCurrentTab('home')} />
          )}
          {currentTab === 'integrations-jira' && (
            <IntegrationsPanel providerFilter="JIRA" onBackHome={() => setCurrentTab('home')} />
          )}
          {currentTab === 'integrations-gitlab' && (
            <IntegrationsPanel providerFilter="GITLAB" onBackHome={() => setCurrentTab('home')} />
          )}
          {currentTab === 'integrations-github' && (
            <IntegrationsPanel providerFilter="GITHUB" onBackHome={() => setCurrentTab('home')} />
          )}

          {currentTab === 'playwright' && (
            <PlaywrightRecorderPanel
              projects={projects}
              onBackHome={() => setCurrentTab('home')}
            />
          )}

          {currentTab === 'history' && (
            <HistoryPanel
              onOpenWizard={openWizard}
              onResumeGeneration={resumeGeneration}
              onBackHome={() => setCurrentTab('home')}
            />
          )}

          {currentTab === 'reports' && (
            <StatsPanel
              analytics={analytics}
              stats={stats}
              onBackHome={() => setCurrentTab('home')}
              onCreateAutomation={openWizard}
            />
          )}

          {currentTab === 'settings' && (
            <SettingsPanel onBackHome={() => setCurrentTab('home')} />
          )}

          {currentTab.startsWith('admin-') && (
            <div>
              <div className="tab-placeholder-view" style={{ marginBottom: 12, padding: '12px 20px' }}>
                <button
                  type="button"
                  className="back-to-home-btn"
                  onClick={() => setCurrentTab('home')}
                  style={{ marginBottom: 0 }}
                >
                  ← Home
                </button>
              </div>
              <AdminPanel section={currentTab} />
            </div>
          )}
        </main>
      </div>

      <AutomationWizardModal
        isOpen={isWizardOpen}
        onClose={() => {
          setIsWizardOpen(false);
          setResumeGenerationId(null);
        }}
        onSuccess={() => {
          loadData();
        }}
        selectedSources={selectedSources}
        resumeGenerationId={resumeGenerationId}
        onConsumedResume={() => setResumeGenerationId(null)}
      />
      <HelpGuideModal isOpen={helpOpen} onClose={() => setHelpOpen(false)} />

      <NotificationDrawer
        isOpen={isNotificationDrawerOpen}
        onClose={() => setIsNotificationDrawerOpen(false)}
        notifications={notifications}
        onMarkAsRead={handleMarkAsRead}
        onNavigate={(section) => setCurrentTab(section)}
        onAccessDecision={handleAccessDecision}
      />
    </div>
  );
};

const AppContent: React.FC = () => {
  const { user, loading } = useAuth();
  const isRecorderPopup =
    typeof window !== 'undefined' &&
    new URLSearchParams(window.location.search).get('pwRecord') === '1';

  if (loading) {
    return (
      <div className="auth-loading-screen">
        <AutoCaseLogo size={44} dark className="auth-logo-mark" />
        <div className="spinner"></div>
        <h2 className="auth-loading-brand">
          Auto<span className="brand-case">Case</span>
        </h2>
        <p>Verifying secure session...</p>
      </div>
    );
  }

  if (!user) {
    return <AuthPage />;
  }

  if (user.status !== 'ACTIVE') {
    return <AccessPendingScreen />;
  }

  if (isRecorderPopup) {
    return <PlaywrightRecorderSession />;
  }

  return <ProtectedDashboard />;
};

export default function App() {
  const isRecorderPopup =
    typeof window !== 'undefined' &&
    new URLSearchParams(window.location.search).get('pwRecord') === '1';

  return (
    <AuthProvider>
      <AppContent />
      {!isRecorderPopup && <AuthModal />}
    </AuthProvider>
  );
}
