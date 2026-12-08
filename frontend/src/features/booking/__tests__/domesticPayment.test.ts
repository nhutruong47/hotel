import { describe, expect, it } from 'vitest';
import { ApiError } from '../../../shared/api/client';
import {
  domesticPaymentErrorKey,
  isTerminalPaymentError,
  parseGatewayReturn,
  safeGatewayUrl,
} from '../domesticPayment';

const q = (s: string) => new URLSearchParams(s);

describe('parseGatewayReturn', () => {
  it('ignores pages that were not reached from a gateway', () => {
    expect(parseGatewayReturn(q('ref=NV-42'))).toBeNull();
    expect(parseGatewayReturn(q('gateway=paypal&vnp_ResponseCode=00'))).toBeNull();
  });

  it('reads a successful VNPay return, booking id from our own TxnRef', () => {
    expect(parseGatewayReturn(q('gateway=vnpay&vnp_ResponseCode=00&vnp_TransactionStatus=00&vnp_TxnRef=NV-42-1733650000000')))
      .toEqual({ gateway: 'vnpay', bookingId: 42, outcome: 'paid' });
  });

  it('treats a cancelled or declined VNPay payment as failed', () => {
    expect(parseGatewayReturn(q('gateway=vnpay&vnp_ResponseCode=24&vnp_TxnRef=NV-42-1')))
      .toEqual({ gateway: 'vnpay', bookingId: 42, outcome: 'failed' });
    expect(parseGatewayReturn(q('gateway=vnpay&vnp_ResponseCode=00&vnp_TransactionStatus=02&vnp_TxnRef=NV-42-1'))?.outcome)
      .toBe('failed');
    expect(parseGatewayReturn(q('gateway=vnpay'))?.outcome).toBe('failed');
  });

  it('reads MoMo results: 0 and 9000 are paid, anything else failed', () => {
    expect(parseGatewayReturn(q('gateway=momo&resultCode=0&orderId=NV-7-1733650000000')))
      .toEqual({ gateway: 'momo', bookingId: 7, outcome: 'paid' });
    expect(parseGatewayReturn(q('gateway=momo&resultCode=9000&orderId=NV-7-1'))?.outcome).toBe('paid');
    expect(parseGatewayReturn(q('gateway=momo&resultCode=1006&orderId=NV-7-1'))?.outcome).toBe('failed');
  });

  it('recognises the sandbox mock flow of an unconfigured gateway', () => {
    expect(parseGatewayReturn(q('gateway=vnpay&mock=true&bookingId=42')))
      .toEqual({ gateway: 'vnpay', bookingId: 42, outcome: 'sandbox' });
    expect(parseGatewayReturn(q('gateway=momo&mock=true&bookingId=42abc'))?.bookingId).toBeNull();
  });

  it('only takes a booking id from the NV-<id> reference format', () => {
    expect(parseGatewayReturn(q('gateway=vnpay&vnp_ResponseCode=00&vnp_TxnRef=XX-42-1'))?.bookingId).toBeNull();
    expect(parseGatewayReturn(q('gateway=vnpay&vnp_ResponseCode=00&vnp_TxnRef=NV-42abc'))?.bookingId).toBeNull();
    expect(parseGatewayReturn(q('gateway=vnpay&vnp_ResponseCode=00&vnp_TxnRef=NV-42'))?.bookingId).toBe(42);
  });
});

describe('safeGatewayUrl', () => {
  const origin = 'https://villas.example';

  it('follows https gateway links and same-origin sandbox links', () => {
    expect(safeGatewayUrl('https://sandbox.vnpayment.vn/paymentv2/vpcpay.html?a=1', origin))
      .toBe('https://sandbox.vnpayment.vn/paymentv2/vpcpay.html?a=1');
    expect(safeGatewayUrl('/booking/success?gateway=vnpay&mock=true&bookingId=1', origin))
      .toBe('https://villas.example/booking/success?gateway=vnpay&mock=true&bookingId=1');
  });

  it('refuses script and data URLs and empty links', () => {
    expect(safeGatewayUrl('javascript:alert(1)', origin)).toBeNull();
    expect(safeGatewayUrl('data:text/html,hi', origin)).toBeNull();
    expect(safeGatewayUrl('', origin)).toBeNull();
    expect(safeGatewayUrl(undefined, origin)).toBeNull();
  });
});

describe('domesticPaymentErrorKey', () => {
  it('maps backend refusals to guest-facing messages', () => {
    expect(domesticPaymentErrorKey(new ApiError(422, 'HOLD_EXPIRED', 'x'))).toBe('errHoldExpired');
    expect(domesticPaymentErrorKey(new ApiError(409, 'INVALID_BOOKING_STATE', 'x'))).toBe('errNotPayable');
    expect(domesticPaymentErrorKey(new ApiError(503, 'INTEGRATION_NOT_CONFIGURED', 'x'))).toBe('errUnavailable');
    expect(domesticPaymentErrorKey(new ApiError(401, 'UNAUTHORIZED', 'x'))).toBe('errSignIn');
    expect(domesticPaymentErrorKey(new ApiError(403, 'FORBIDDEN', 'Bạn không có quyền'))).toBeNull();
    expect(domesticPaymentErrorKey(new Error('network'))).toBeNull();
  });

  it('tells the parent to reload only when the booking can no longer be paid', () => {
    expect(isTerminalPaymentError(new ApiError(422, 'HOLD_EXPIRED', 'x'))).toBe(true);
    expect(isTerminalPaymentError(new ApiError(409, 'INVALID_BOOKING_STATE', 'x'))).toBe(true);
    expect(isTerminalPaymentError(new ApiError(503, 'INTEGRATION_NOT_CONFIGURED', 'x'))).toBe(false);
  });
});
