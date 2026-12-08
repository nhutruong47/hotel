/**
 * Realtime contract with the backend (ADR-0012) and the mapping from pushed events
 * to React Query caches. Pushes are only hints: the UI never trusts their content
 * for data, it refetches the affected queries through the authorized REST API.
 */

export const REALTIME_PATH = '/api/v1/ws';

export const DESTINATIONS = {
  notifications: '/user/queue/notifications',
  bookings: '/user/queue/bookings',
  staffBookings: '/topic/staff/bookings',
} as const;

export interface BookingStatusMessage {
  bookingId: number;
  roomId: number | null;
  fromStatus: string | null;
  toStatus: string;
  occurredAt: string;
}

export interface NotificationMessage {
  id: number;
  title: string;
  message: string;
  type: string;
  isRead: boolean;
  link?: string | null;
  createdAt: string;
}

type QueryKey = readonly unknown[];
export type QueryKeyMatcher = (queryKey: QueryKey) => boolean;

const STAFF_ROLES = new Set(['STAFF', 'MANAGER', 'ADMIN']);

export function isStaff(role?: string | null): boolean {
  return !!role && STAFF_ROLES.has(role);
}

/** Admin panels whose numbers move when a booking changes state. */
const ADMIN_BOOKING_QUERIES = new Set([
  'dashboard', 'bookings', 'today-checkin', 'today-checkout', 'payments', 'refunds',
  'manual-refunds', 'revenue', 'occupancy', 'reports',
]);

/** Admin panels driven by payment alerts (review required, manual refund). */
const ADMIN_PAYMENT_QUERIES = new Set(['dashboard', 'payments', 'refunds', 'manual-refunds']);

/** Guest-side queries about a user's own bookings (any booking). */
const OWN_BOOKING_LISTS = new Set(['account-bookings', 'my-bookings', 'account-dashboard']);

/** Queries keyed by a booking id: only the changed booking's entries refetch. */
const BOOKING_DETAIL_QUERIES = new Set(['booking', 'booking-timeline', 'booking-payments']);

export function bookingQueryMatcher(message: BookingStatusMessage, staff: boolean): QueryKeyMatcher {
  const bookingId = String(message.bookingId);
  return ([head, second]) => {
    if (typeof head !== 'string') return false;
    if (BOOKING_DETAIL_QUERIES.has(head)) return String(second) === bookingId;
    if (OWN_BOOKING_LISTS.has(head)) return true;
    // Availability calendars: a new, cancelled or expired booking changes them.
    if (head === 'booked-dates') return true;
    if (staff && head === 'admin') return ADMIN_BOOKING_QUERIES.has(String(second));
    return false;
  };
}

export function notificationQueryMatcher(message: NotificationMessage, staff: boolean): QueryKeyMatcher {
  return ([head, second]) => {
    if (head === 'notifications' || head === 'account-dashboard') return true;
    if (staff && message.type === 'PAYMENT' && head === 'admin') return ADMIN_PAYMENT_QUERIES.has(String(second));
    return false;
  };
}

/** After a reconnect, events may have been missed: refresh everything realtime would have touched. */
export function catchUpMatcher(staff: boolean): QueryKeyMatcher {
  return ([head, second]) => {
    if (typeof head !== 'string') return false;
    if (head === 'notifications' || head === 'booked-dates') return true;
    if (BOOKING_DETAIL_QUERIES.has(head) || OWN_BOOKING_LISTS.has(head)) return true;
    if (staff && head === 'admin') return ADMIN_BOOKING_QUERIES.has(String(second));
    return false;
  };
}

/** Same origin by default (nginx in production, the Next.js /api rewrite in development). */
export function realtimeUrl(location: Pick<Location, 'protocol' | 'host'>, override?: string): string {
  if (override) return override;
  const scheme = location.protocol === 'https:' ? 'wss:' : 'ws:';
  return `${scheme}//${location.host}${REALTIME_PATH}`;
}

/** Parses a frame body; returns null for anything that is not a JSON object. */
export function parseBody<T>(body: string): T | null {
  try {
    const value = JSON.parse(body);
    return value && typeof value === 'object' ? (value as T) : null;
  } catch {
    return null;
  }
}

/** Only same-site relative links are followed from a toast. */
export function safeInternalLink(link?: string | null): string | null {
  return link && link.startsWith('/') && !link.startsWith('//') ? link : null;
}
