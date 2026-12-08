import { describe, expect, it } from 'vitest';
import {
  bookingQueryMatcher,
  catchUpMatcher,
  isStaff,
  notificationQueryMatcher,
  parseBody,
  realtimeUrl,
  safeInternalLink,
  type BookingStatusMessage,
  type NotificationMessage,
} from '../realtimeEvents';

const paid: BookingStatusMessage = {
  bookingId: 42,
  roomId: 7,
  fromStatus: 'PENDING_PAYMENT',
  toStatus: 'PAID',
  occurredAt: '2026-12-08T10:00:00',
};

const paymentAlert: NotificationMessage = {
  id: 1,
  title: 'Thanh toán cần đối soát',
  message: 'Payment #9',
  type: 'PAYMENT',
  isRead: false,
  link: '/admin',
  createdAt: '2026-12-08T10:00:00',
};

describe('realtime event → query invalidation', () => {
  it('refreshes only the changed booking among detail queries (ids as number or string)', () => {
    const matches = bookingQueryMatcher(paid, false);
    expect(matches(['booking', '42'])).toBe(true);
    expect(matches(['booking', 42])).toBe(true);
    expect(matches(['booking-timeline', '42'])).toBe(true);
    expect(matches(['booking-payments', '42'])).toBe(true);
    expect(matches(['booking', '43'])).toBe(false);
  });

  it('refreshes the guest booking lists and availability calendars', () => {
    const matches = bookingQueryMatcher(paid, false);
    expect(matches(['account-bookings'])).toBe(true);
    expect(matches(['my-bookings'])).toBe(true);
    expect(matches(['account-dashboard'])).toBe(true);
    expect(matches(['booked-dates', 'villa-7'])).toBe(true);
    expect(matches(['villas'])).toBe(false);
    expect(matches(['profile'])).toBe(false);
  });

  it('touches admin panels only for staff', () => {
    expect(bookingQueryMatcher(paid, false)(['admin', 'bookings'])).toBe(false);
    const staff = bookingQueryMatcher(paid, true);
    expect(staff(['admin', 'bookings'])).toBe(true);
    expect(staff(['admin', 'dashboard'])).toBe(true);
    expect(staff(['admin', 'revenue', '2026-12-01', '2026-12-31'])).toBe(true);
    expect(staff(['admin', 'rooms'])).toBe(false);
    expect(staff(['admin', 'promotions'])).toBe(false);
  });

  it('notifications refresh the inbox, and payment alerts refresh the staff payment queues', () => {
    expect(notificationQueryMatcher(paymentAlert, false)(['notifications'])).toBe(true);
    expect(notificationQueryMatcher(paymentAlert, false)(['account-dashboard'])).toBe(true);
    expect(notificationQueryMatcher(paymentAlert, false)(['admin', 'payments'])).toBe(false);
    expect(notificationQueryMatcher(paymentAlert, true)(['admin', 'manual-refunds'])).toBe(true);
    expect(notificationQueryMatcher({ ...paymentAlert, type: 'BOOKING' }, true)(['admin', 'payments'])).toBe(false);
  });

  it('catch-up after a reconnect covers what pushes would have touched', () => {
    expect(catchUpMatcher(false)(['notifications'])).toBe(true);
    expect(catchUpMatcher(false)(['booking', '1'])).toBe(true);
    expect(catchUpMatcher(false)(['admin', 'bookings'])).toBe(false);
    expect(catchUpMatcher(true)(['admin', 'bookings'])).toBe(true);
    expect(catchUpMatcher(true)(['blogs'])).toBe(false);
  });
});

describe('realtime helpers', () => {
  it('recognises staff roles', () => {
    expect(isStaff('ADMIN')).toBe(true);
    expect(isStaff('MANAGER')).toBe(true);
    expect(isStaff('STAFF')).toBe(true);
    expect(isStaff('USER')).toBe(false);
    expect(isStaff(undefined)).toBe(false);
  });

  it('builds a same-origin socket URL that follows the page scheme', () => {
    expect(realtimeUrl({ protocol: 'https:', host: 'nhuvillas.vn' })).toBe('wss://nhuvillas.vn/api/v1/ws');
    expect(realtimeUrl({ protocol: 'http:', host: 'localhost:5173' })).toBe('ws://localhost:5173/api/v1/ws');
    expect(realtimeUrl({ protocol: 'http:', host: 'x' }, 'ws://localhost:8080/api/v1/ws')).toBe(
      'ws://localhost:8080/api/v1/ws',
    );
  });

  it('parses only JSON objects', () => {
    expect(parseBody<{ a: number }>('{"a":1}')).toEqual({ a: 1 });
    expect(parseBody('not json')).toBeNull();
    expect(parseBody('42')).toBeNull();
    expect(parseBody('null')).toBeNull();
  });

  it('follows only internal links from a toast', () => {
    expect(safeInternalLink('/account/bookings/1')).toBe('/account/bookings/1');
    expect(safeInternalLink('//evil.example/x')).toBeNull();
    expect(safeInternalLink('https://evil.example')).toBeNull();
    expect(safeInternalLink('javascript:alert(1)')).toBeNull();
    expect(safeInternalLink(null)).toBeNull();
  });
});
