import { ApiError } from '../../shared/api/client';
import type { DomesticMethodCode } from '../../shared/api/integrations';

/** Shared by checkout, the success page and the account booking page (one request per 5 minutes). */
export const DOMESTIC_METHODS_QUERY_KEY = ['payments', 'domestic-methods'] as const;

export const DOMESTIC_METHOD_NAMES: Record<DomesticMethodCode, string> = {
  VIETQR: 'VietQR',
  VNPAY: 'VNPay',
  MOMO: 'MoMo',
};

export type GatewayName = 'vnpay' | 'momo';

export const GATEWAY_NAMES: Record<GatewayName, string> = { vnpay: 'VNPay', momo: 'MoMo' };

/**
 * What the gateway said when it sent the guest back to /booking/success. Display only: the
 * booking is confirmed by the signed IPN, never by these query parameters.
 * - paid: the gateway reports success; wait for the IPN to confirm the booking.
 * - failed: cancelled or declined; the guest can try again.
 * - sandbox: the mock flow of an unconfigured gateway; nothing was charged.
 */
export type GatewayReturn = {
  gateway: GatewayName;
  bookingId: number | null;
  outcome: 'paid' | 'failed' | 'sandbox';
};

/** Same format the backend issues and accepts: NV-<bookingId>-<timestamp>. */
const BOOKING_REF = /^NV-(\d{1,9})(?:-|$)/;

function bookingIdFrom(ref: string | null): number | null {
  const m = ref ? BOOKING_REF.exec(ref.trim()) : null;
  return m ? Number(m[1]) : null;
}

export function parseGatewayReturn(params: URLSearchParams): GatewayReturn | null {
  const gateway = params.get('gateway');
  if (gateway !== 'vnpay' && gateway !== 'momo') return null;

  if (params.get('mock') === 'true') {
    const raw = params.get('bookingId');
    const bookingId = raw && /^\d{1,9}$/.test(raw) ? Number(raw) : null;
    return { gateway, bookingId, outcome: 'sandbox' };
  }

  if (gateway === 'vnpay') {
    const code = params.get('vnp_ResponseCode');
    const status = params.get('vnp_TransactionStatus');
    const paid = code === '00' && (status === null || status === '00');
    return { gateway, bookingId: bookingIdFrom(params.get('vnp_TxnRef')), outcome: paid ? 'paid' : 'failed' };
  }

  // MoMo: resultCode 0 = paid, 9000 = authorised (captured by MoMo afterwards).
  const result = params.get('resultCode');
  const paid = result === '0' || result === '9000';
  return { gateway, bookingId: bookingIdFrom(params.get('orderId')), outcome: paid ? 'paid' : 'failed' };
}

/** Only follow http(s) links from the gateway response (never javascript:, data:, …). */
export function safeGatewayUrl(url: string | null | undefined, origin: string): string | null {
  if (!url) return null;
  try {
    const parsed = new URL(url, origin);
    return parsed.protocol === 'https:' || parsed.protocol === 'http:' ? parsed.href : null;
  } catch {
    return null;
  }
}

export type DomesticPaymentErrorKey =
  | 'errHoldExpired'
  | 'errNotPayable'
  | 'errUnavailable'
  | 'errSignIn';

/** Maps the backend's refusal to a translation key; null = show the server's own message. */
export function domesticPaymentErrorKey(error: unknown): DomesticPaymentErrorKey | null {
  if (!(error instanceof ApiError)) return null;
  switch (error.code) {
    case 'HOLD_EXPIRED':
      return 'errHoldExpired';
    case 'INVALID_BOOKING_STATE':
      return 'errNotPayable';
    case 'INTEGRATION_NOT_CONFIGURED':
    case 'INTEGRATION_UNAVAILABLE':
      return 'errUnavailable';
    default:
      return error.status === 401 ? 'errSignIn' : error.status === 503 ? 'errUnavailable' : null;
  }
}

/** Errors after which the panel cannot help any more: the parent should reload the booking. */
export function isTerminalPaymentError(error: unknown): boolean {
  const key = domesticPaymentErrorKey(error);
  return key === 'errHoldExpired' || key === 'errNotPayable';
}
