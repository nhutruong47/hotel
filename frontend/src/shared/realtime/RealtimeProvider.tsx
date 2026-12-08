'use client';

import { useCallback, useEffect, useRef, useState, type ReactNode } from 'react';
import Link from 'next/link';
import { useQueryClient } from '@tanstack/react-query';
import { Client, ReconnectionTimeMode, type IMessage } from '@stomp/stompjs';
import { useSession } from '../auth/SessionProvider';
import { useTranslation } from '../i18n/hooks';
import {
  DESTINATIONS,
  bookingQueryMatcher,
  catchUpMatcher,
  isStaff,
  notificationQueryMatcher,
  parseBody,
  realtimeUrl,
  safeInternalLink,
  type BookingStatusMessage,
  type NotificationMessage,
  type QueryKeyMatcher,
} from './realtimeEvents';

const ENABLED = process.env.NEXT_PUBLIC_REALTIME_ENABLED !== 'false';
const URL_OVERRIDE = process.env.NEXT_PUBLIC_REALTIME_URL || undefined;
const HEARTBEAT_MS = 10_000;
const SESSION_RECHECK_MS = 30_000;
const TOAST_MS = 6_000;
const MAX_TOASTS = 3;

/**
 * Keeps one STOMP connection per signed-in tab (ADR-0012) and turns pushes into
 * React Query invalidations, so every page that shows bookings, payments or
 * notifications refreshes itself without polling. New notifications also show a
 * short toast.
 *
 * The socket uses the session cookie; it is opened only once the server has
 * confirmed the session, and closed on sign-out. When the server closes it (session
 * ended, role changed) the session is re-checked: a signed-out user stops
 * reconnecting, a changed role reconnects with the right subscriptions.
 */
export function RealtimeProvider({ children }: { children: ReactNode }) {
  const { user, loading, refresh } = useSession();
  const queryClient = useQueryClient();
  const [toasts, setToasts] = useState<NotificationMessage[]>([]);
  const timers = useRef(new Map<number, ReturnType<typeof setTimeout>>());

  const userId = user?.id;
  const role = user?.role;

  const dismiss = useCallback((id: number) => {
    setToasts((current) => current.filter((t) => t.id !== id));
    const timer = timers.current.get(id);
    if (timer) clearTimeout(timer);
    timers.current.delete(id);
  }, []);

  useEffect(() => {
    if (!ENABLED || loading || !userId || typeof window === 'undefined' || !('WebSocket' in window)) {
      return undefined;
    }
    const staff = isStaff(role);
    const invalidate = (matches: QueryKeyMatcher) =>
      queryClient.invalidateQueries({ predicate: (query) => matches(query.queryKey) });

    const onNotification = (frame: IMessage) => {
      const message = parseBody<NotificationMessage>(frame.body);
      if (!message || typeof message.id !== 'number') return;
      void invalidate(notificationQueryMatcher(message, staff));
      setToasts((current) => [message, ...current.filter((t) => t.id !== message.id)].slice(0, MAX_TOASTS));
      timers.current.set(message.id, setTimeout(() => dismiss(message.id), TOAST_MS));
    };
    const onBooking = (frame: IMessage) => {
      const message = parseBody<BookingStatusMessage>(frame.body);
      if (!message || typeof message.bookingId !== 'number') return;
      void invalidate(bookingQueryMatcher(message, staff));
    };

    let connectedBefore = false;
    let lastSessionCheck = 0;
    const client = new Client({
      brokerURL: realtimeUrl(window.location, URL_OVERRIDE),
      heartbeatIncoming: HEARTBEAT_MS,
      heartbeatOutgoing: HEARTBEAT_MS,
      connectionTimeout: 10_000,
      reconnectDelay: 2_000,
      reconnectTimeMode: ReconnectionTimeMode.EXPONENTIAL,
      maxReconnectDelay: 60_000,
      debug: () => undefined,
    });

    client.onConnect = () => {
      client.subscribe(DESTINATIONS.notifications, onNotification);
      client.subscribe(DESTINATIONS.bookings, onBooking);
      if (staff) {
        client.subscribe(DESTINATIONS.staffBookings, onBooking);
      }
      // Anything that changed while the socket was down was not pushed.
      if (connectedBefore) {
        void invalidate(catchUpMatcher(staff));
      }
      connectedBefore = true;
    };

    // Closed by the server (1008: session ended or access changed) or a refused
    // handshake (401 shows up as 1006): ask the server who we are now. If the session
    // is gone the user becomes null and this effect tears the client down.
    client.onWebSocketClose = () => {
      const now = Date.now();
      if (now - lastSessionCheck >= SESSION_RECHECK_MS) {
        lastSessionCheck = now;
        void refresh();
      }
    };

    client.activate();
    return () => {
      void client.deactivate();
    };
  }, [loading, userId, role, queryClient, refresh, dismiss]);

  // Drop toasts and timers when the user signs out or the provider unmounts.
  useEffect(() => {
    const pending = timers.current;
    if (!userId) {
      pending.forEach((timer) => clearTimeout(timer));
      pending.clear();
      setToasts([]);
    }
    return undefined;
  }, [userId]);

  useEffect(() => {
    const pending = timers.current;
    return () => {
      pending.forEach((timer) => clearTimeout(timer));
      pending.clear();
    };
  }, []);

  return (
    <>
      {children}
      <RealtimeToasts toasts={toasts} onDismiss={dismiss} />
    </>
  );
}

function RealtimeToasts({ toasts, onDismiss }: { toasts: NotificationMessage[]; onDismiss: (id: number) => void }) {
  const { t } = useTranslation();
  return (
    <div
      aria-live="polite"
      aria-atomic="false"
      className="pointer-events-none fixed bottom-6 right-4 z-[70] flex w-[min(92vw,360px)] flex-col gap-3 sm:right-6"
    >
      {toasts.map((toast) => {
        const href = safeInternalLink(toast.link);
        return (
          <div
            key={toast.id}
            role="status"
            className="pointer-events-auto rounded-2xl border border-brand-ink/8 bg-brand-paper p-4 shadow-[0_8px_40px_rgba(32,52,43,0.16)]"
          >
            <div className="flex items-start gap-3">
              <span aria-hidden="true" className="mt-1.5 h-2 w-2 shrink-0 rounded-full bg-brand-forest" />
              <div className="min-w-0 flex-1">
                {href ? (
                  <Link href={href} onClick={() => onDismiss(toast.id)} className="block">
                    <p className="truncate text-sm font-semibold text-brand-charcoal">{toast.title}</p>
                    <p className="mt-0.5 line-clamp-2 text-xs text-brand-ink/70">{toast.message}</p>
                  </Link>
                ) : (
                  <>
                    <p className="truncate text-sm font-semibold text-brand-charcoal">{toast.title}</p>
                    <p className="mt-0.5 line-clamp-2 text-xs text-brand-ink/70">{toast.message}</p>
                  </>
                )}
              </div>
              <button
                type="button"
                onClick={() => onDismiss(toast.id)}
                aria-label={t('common.close')}
                className="-m-1 rounded-full p-1 text-brand-ink/40 transition-colors hover:bg-brand-ink/5 hover:text-brand-ink"
              >
                <svg xmlns="http://www.w3.org/2000/svg" width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
                  <path d="M18 6 6 18" /><path d="m6 6 12 12" />
                </svg>
              </button>
            </div>
          </div>
        );
      })}
    </div>
  );
}
