/**
 * The "Mock" checkout option only simulates success in the browser: the booking stays
 * PENDING_PAYMENT and expires like any unpaid hold. Offer it in `next dev`, or in a build
 * made with NEXT_PUBLIC_ENABLE_MOCK_PAYMENT=true (local/staging demos); never by default.
 */
export function mockPaymentAllowed(nodeEnv: string | undefined, flag: string | undefined): boolean {
  return nodeEnv === 'development' || flag === 'true';
}

// Literal process.env.* reads so Next inlines the values at build time.
export const MOCK_PAYMENT_ENABLED = mockPaymentAllowed(
  process.env.NODE_ENV,
  process.env.NEXT_PUBLIC_ENABLE_MOCK_PAYMENT,
);

/** Tailwind needs whole class names in the source, so map the option count to one. */
export const PAYMENT_GRID_COLS: Record<number, string> = {
  1: '',
  2: 'sm:grid-cols-2',
  3: 'sm:grid-cols-3',
};
