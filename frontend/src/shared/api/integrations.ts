import { api, API_PATHS } from './client';
import type { SessionUser } from '../auth/SessionProvider';

/**
 * GET /auth/oauth/providers. The client ids are public (the buttons need them) and
 * null when that provider is off.
 */
export interface OAuthProviders {
    google: boolean;
    apple: boolean;
    googleClientId: string | null;
    appleClientId: string | null;
}

/** GET /captcha/config: whether the backend enforces Turnstile, and the public site key. */
export interface CaptchaConfig {
    enabled: boolean;
    siteKey: string | null;
}

export interface VietQrPayload {
    bookingId: number;
    bankId: string;
    accountNo: string;
    accountName: string;
    amount: number;
    currency: string;
    transferContent: string;
    qrImageUrl: string;
    configured: boolean;
}

export type DomesticMethodCode = 'VIETQR' | 'VNPAY' | 'MOMO';

/** GET /payments/domestic/methods: usable methods in display order; sandbox = mock flow, no real money. */
export interface DomesticMethod {
    method: DomesticMethodCode;
    sandbox: boolean;
}

export interface FxRatesResponse {
    base: string;
    rates: Record<string, number>;
    source: string;
    updatedAt: string;
}

export interface DalatWeatherResponse {
    location: string;
    temperatureC: number;
    humidityPercent: number;
    condition: string;
    recommendedActivity: string;
    source: string;
}

export interface NearbyLandmarksResponse {
    provider: string;
    source: string;
    latitude: number;
    longitude: number;
    directionsUrl: string;
    landmarks: Array<{
        name: string;
        category?: string;
        distanceKm?: number;
        driveMinutes?: number;
        vicinity?: string;
        rating?: number;
    }>;
}

export interface SmartLockCodeResponse {
    provisioned: boolean;
    id?: number;
    bookingId?: number;
    provider?: string;
    pinCode?: string;
    validFrom?: string;
    validTo?: string;
    status?: string;
}

export interface EInvoiceResponse {
    issued: boolean;
    id?: number;
    bookingId?: number;
    provider?: string;
    invoiceNumber?: string;
    lookupCode?: string;
    pdfUrl?: string;
    taxCode?: string;
    companyName?: string;
    totalAmount?: number;
    vatAmount?: number;
    status?: string;
    issuedAt?: string;
}

export interface IntegrationsStatusResponse {
    phase1ProductionCore: Record<string, boolean>;
    phase2ProductVnGlobal: Record<string, boolean>;
    phase3LuxuryEnterprise: Record<string, boolean>;
}

export const integrationsApi = {
    getOAuthProviders: () => api.get<OAuthProviders>(API_PATHS.auth.oauthProviders),
    getCaptchaConfig: () => api.get<CaptchaConfig>(API_PATHS.captchaConfig),
    loginWithGoogle: (idToken: string) => api.post<SessionUser>(API_PATHS.auth.oauthGoogle, { idToken }),
    /** One-time nonce for the next Apple sign-in, bound to this browser session. */
    getOAuthNonce: () => api.post<{ nonce: string }>(API_PATHS.auth.oauthNonce),
    loginWithApple: (idToken: string, fullName?: string) =>
        api.post<SessionUser>(API_PATHS.auth.oauthApple, { idToken, fullName }),

    getDomesticMethods: () =>
        api.get<{ methods: DomesticMethod[] }>(API_PATHS.payments.domesticMethods).then((res) => res.methods ?? []),
    getVietQr: (bookingId: number | string) => api.get<VietQrPayload>(API_PATHS.payments.vietQr(bookingId)),
    createVnPayCheckout: (bookingId: number | string) =>
        api.post<{ configured: boolean; paymentUrl: string; txnRef: string }>(API_PATHS.payments.vnPay(bookingId)),
    createMomoCheckout: (bookingId: number | string) =>
        api.post<{ configured: boolean; payUrl?: string; qrCodeUrl?: string; orderId: string }>(
            API_PATHS.payments.momo(bookingId),
        ),

    getCurrencyRates: () => api.get<FxRatesResponse>(API_PATHS.integrations.currencyRates),
    getDalatWeather: () => api.get<DalatWeatherResponse>(API_PATHS.integrations.dalatWeather),
    getVillaNearby: (roomId: number | string) =>
        api.get<NearbyLandmarksResponse>(API_PATHS.integrations.villaNearby(roomId)),

    getSmartLockCode: (bookingId: number | string) =>
        api.get<SmartLockCodeResponse>(API_PATHS.integrations.smartLockByBooking(bookingId)),
    getEInvoice: (bookingId: number | string) =>
        api.get<EInvoiceResponse>(API_PATHS.integrations.einvoice(bookingId)),
    issueEInvoice: (
        bookingId: number | string,
        payload: { taxCode: string; companyName: string; companyAddress?: string; buyerEmail?: string },
    ) => api.post<EInvoiceResponse>(API_PATHS.integrations.einvoice(bookingId), payload),

    getAdminIntegrationStatus: () =>
        api.get<IntegrationsStatusResponse>(API_PATHS.integrations.adminStatus),
};

/**
 * Lightweight client-side product analytics wrapper (PostHog / console no-op when unconfigured).
 */
export function trackProductEvent(eventName: string, properties?: Record<string, unknown>): void {
    if (typeof window === 'undefined') return;
    const key = process.env.NEXT_PUBLIC_POSTHOG_KEY;
    const host = process.env.NEXT_PUBLIC_POSTHOG_HOST || 'https://us.i.posthog.com';
    if (!key) return;
    try {
        void fetch(`${host}/capture/`, {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({
                api_key: key,
                event: eventName,
                distinct_id: 'browser-guest',
                properties: { ...properties, $current_url: window.location.href },
            }),
            keepalive: true,
        });
    } catch {
        // Never block UI on analytics failures
    }
}
