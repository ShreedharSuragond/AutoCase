import React, { useState } from 'react';
import { X, Bell, CheckCircle2, AlertCircle, Info, ExternalLink } from 'lucide-react';
import type { AppNotification } from '../types';

interface NotificationDrawerProps {
  isOpen: boolean;
  onClose: () => void;
  notifications: AppNotification[];
  onMarkAsRead: (id: string) => void;
  onNavigate?: (section: string) => void;
  onAccessDecision?: (
    notificationId: string,
    decision: 'approve' | 'deny',
    pendingUserId?: string,
    requesterEmail?: string
  ) => Promise<void>;
}

function isAccessRequest(n: AppNotification): boolean {
  const title = (n.title || '').toLowerCase();
  const message = (n.message || '').toLowerCase();
  return title.startsWith('access request:') || message.includes('requested access to autocase');
}

function parsePendingUserId(link?: string): string | undefined {
  if (!link) return undefined;
  try {
    const url = new URL(link, window.location.origin);
    return url.searchParams.get('pendingUserId') || undefined;
  } catch {
    const match = link.match(/pendingUserId=([0-9a-f-]{36})/i);
    return match?.[1];
  }
}

function parseRequesterEmail(message?: string): string | undefined {
  if (!message) return undefined;
  const match = message.match(/\(([^\s)]+@[^\s)]+)\)/);
  return match?.[1];
}

function isInternalAppLink(link?: string): boolean {
  if (!link) return false;
  return link.startsWith('/?') || link.startsWith('/#') || link.startsWith('/admin') || link.startsWith('?');
}

function sectionFromLink(link?: string): string | undefined {
  if (!link) return undefined;
  try {
    const url = new URL(link, window.location.origin);
    return url.searchParams.get('section') || undefined;
  } catch {
    const match = link.match(/section=([^&]+)/);
    return match?.[1] ? decodeURIComponent(match[1]) : undefined;
  }
}

export const NotificationDrawer: React.FC<NotificationDrawerProps> = ({
  isOpen,
  onClose,
  notifications,
  onMarkAsRead,
  onNavigate,
  onAccessDecision,
}) => {
  const [busyId, setBusyId] = useState<string | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);
  const [resolvedIds, setResolvedIds] = useState<Record<string, 'approved' | 'denied'>>({});

  if (!isOpen) return null;

  const getIcon = (type: string) => {
    switch (type) {
      case 'SUCCESS':
        return <CheckCircle2 size={16} className="text-green" />;
      case 'WARNING':
      case 'ERROR':
        return <AlertCircle size={16} className="text-amber" />;
      default:
        return <Info size={16} className="text-primary" />;
    }
  };

  const handleDecision = async (n: AppNotification, decision: 'approve' | 'deny') => {
    if (!onAccessDecision) return;
    setBusyId(n.id);
    setActionError(null);
    try {
      await onAccessDecision(
        n.id,
        decision,
        parsePendingUserId(n.link),
        parseRequesterEmail(n.message)
      );
      setResolvedIds((prev) => ({ ...prev, [n.id]: decision === 'approve' ? 'approved' : 'denied' }));
      onMarkAsRead(n.id);
    } catch (err) {
      setActionError(err instanceof Error ? err.message : 'Action failed');
    } finally {
      setBusyId(null);
    }
  };

  return (
    <div className="drawer-backdrop" onClick={onClose}>
      <div className="notification-drawer" onClick={(e) => e.stopPropagation()}>
        <div className="drawer-header">
          <div className="drawer-title-left">
            <Bell size={18} />
            <h3>Notification Center</h3>
          </div>
          <button className="drawer-close-btn" onClick={onClose}>
            <X size={18} />
          </button>
        </div>

        <div className="drawer-content">
          {actionError && <p className="notification-action-error">{actionError}</p>}
          {notifications.length === 0 ? (
            <div className="drawer-empty-state">
              <Bell size={32} className="text-muted" />
              <p>No notifications at this time</p>
            </div>
          ) : (
            <div className="notifications-list">
              {notifications.map((n) => {
                const accessReq = isAccessRequest(n);
                const resolved = resolvedIds[n.id];
                const internal = isInternalAppLink(n.link);
                const section = sectionFromLink(n.link);

                return (
                  <div
                    key={n.id}
                    className={`notification-item ${n.isRead ? 'read' : 'unread'}`}
                    onClick={() => !n.isRead && onMarkAsRead(n.id)}
                  >
                    <div className="notification-icon-col">{getIcon(n.type)}</div>
                    <div className="notification-text-col">
                      <div className="notification-item-header">
                        <strong>{n.title}</strong>
                        {!n.isRead && <span className="unread-dot"></span>}
                      </div>
                      <p className="notification-message">{n.message}</p>

                      {accessReq && !resolved && onAccessDecision && (
                        <div
                          className="notification-access-actions"
                          onClick={(e) => e.stopPropagation()}
                        >
                          <button
                            type="button"
                            className="btn-primary-sm"
                            disabled={busyId === n.id}
                            onClick={() => void handleDecision(n, 'approve')}
                          >
                            {busyId === n.id ? 'Working…' : 'Approve'}
                          </button>
                          <button
                            type="button"
                            className="btn-secondary-sm"
                            disabled={busyId === n.id}
                            onClick={() => void handleDecision(n, 'deny')}
                          >
                            Deny
                          </button>
                        </div>
                      )}

                      {resolved && (
                        <p className={`notification-resolved ${resolved}`}>
                          {resolved === 'approved' ? 'Approved' : 'Denied'}
                        </p>
                      )}

                      {n.link && !accessReq && (
                        internal && section && onNavigate ? (
                          <button
                            type="button"
                            className="notification-link"
                            onClick={(e) => {
                              e.stopPropagation();
                              onNavigate(section);
                              onClose();
                            }}
                          >
                            Open {section.replace(/-/g, ' ')}
                          </button>
                        ) : (
                          <a
                            href={n.link}
                            target="_blank"
                            rel="noreferrer"
                            className="notification-link"
                            onClick={(e) => e.stopPropagation()}
                          >
                            <span>Open link</span>
                            <ExternalLink size={11} />
                          </a>
                        )
                      )}

                      {accessReq && n.link && onNavigate && section && (
                        <button
                          type="button"
                          className="notification-link"
                          onClick={(e) => {
                            e.stopPropagation();
                            onNavigate(section);
                            onClose();
                          }}
                        >
                          Open Admin → Users
                        </button>
                      )}
                    </div>
                  </div>
                );
              })}
            </div>
          )}
        </div>
      </div>
    </div>
  );
};
