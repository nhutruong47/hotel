import { describe, expect, it } from 'vitest';
import { mockPaymentAllowed } from '../paymentOptions';

describe('mockPaymentAllowed', () => {
  it('is hidden in production builds unless explicitly enabled', () => {
    expect(mockPaymentAllowed('production', undefined)).toBe(false);
    expect(mockPaymentAllowed('production', 'false')).toBe(false);
    expect(mockPaymentAllowed('production', '1')).toBe(false);
    expect(mockPaymentAllowed('production', 'true')).toBe(true);
  });

  it('is offered while developing with next dev', () => {
    expect(mockPaymentAllowed('development', undefined)).toBe(true);
  });

  it('is hidden in tests and unknown environments', () => {
    expect(mockPaymentAllowed('test', undefined)).toBe(false);
    expect(mockPaymentAllowed(undefined, undefined)).toBe(false);
  });
});
