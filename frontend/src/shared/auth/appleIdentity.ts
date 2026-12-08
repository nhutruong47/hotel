/**
 * Sign in with Apple JS for the "Sign in with Apple" button (ADR-0013).
 *
 * Popup mode: Apple resolves `AppleID.auth.signIn()` with an ID token (JWT) and the
 * backend verifies its signature against Apple's JWKS. Each attempt carries a one-time
 * nonce issued by the backend to this browser session, which Apple copies into the token,
 * so a leaked token cannot be replayed elsewhere.
 *
 * Reference: https://developer.apple.com/documentation/sign_in_with_apple/sign_in_with_apple_js
 */

import { createScriptLoader, type ScriptHost } from './scriptLoader';

export const APPLE_ID_SRC =
    'https://appleid.cdn-apple.com/appleauth/static/jsapi/appleid/1/en_US/appleid.auth.js';

export interface AppleAuthConfig {
    clientId: string;
    scope: string;
    redirectURI: string;
    state: string;
    nonce: string;
    usePopup: boolean;
}

export interface AppleSignInResponse {
    authorization: { id_token: string; code?: string; state?: string };
    /** Sent only the first time a person authorises this app; Apple never sends it again. */
    user?: { email?: string; name?: { firstName?: string; lastName?: string } };
}

export interface AppleAuth {
    init(config: AppleAuthConfig): void;
    signIn(): Promise<AppleSignInResponse>;
}

export interface AppleWindow {
    AppleID?: { auth?: AppleAuth };
}

export function createAppleIdLoader(win: AppleWindow, doc: ScriptHost) {
    return createScriptLoader(APPLE_ID_SRC, () => win.AppleID?.auth, doc, 'Sign in with Apple JS');
}

let browserLoader: (() => Promise<AppleAuth>) | null = null;

/** Browser-only: call from an effect, never during server rendering. */
export function loadAppleId(): Promise<AppleAuth> {
    browserLoader ??= createAppleIdLoader(window as unknown as AppleWindow, document as unknown as ScriptHost);
    return browserLoader();
}

/**
 * The guest's name from Apple's first-authorisation `user` object. Vietnamese names put
 * the family name first ("Nguyễn Văn An"), so the Vietnamese UI joins last + first.
 */
export function appleFullName(user: AppleSignInResponse['user'], lang: 'vi' | 'en'): string | undefined {
    const first = user?.name?.firstName?.trim() ?? '';
    const last = user?.name?.lastName?.trim() ?? '';
    const parts = lang === 'vi' ? [last, first] : [first, last];
    const name = parts.filter(Boolean).join(' ');
    return name || undefined;
}

/** What went wrong in `AppleID.auth.signIn()`; it rejects with `{ error: string }`. */
export function appleSignInFailure(error: unknown): 'cancelled' | 'popup_blocked' | 'failed' {
    const code = typeof error === 'object' && error !== null ? (error as { error?: unknown }).error : undefined;
    switch (code) {
        case 'popup_closed_by_user':
        case 'user_cancelled_authorize':
        case 'user_trigger_new_signin_flow':
            return 'cancelled';
        case 'popup_blocked_by_browser':
            return 'popup_blocked';
        default:
            return 'failed';
    }
}

/** An unguessable `state` value; Apple echoes it back and the button checks it. */
export function randomState(crypto: Pick<Crypto, 'getRandomValues'> = globalThis.crypto): string {
    const bytes = crypto.getRandomValues(new Uint8Array(16));
    return Array.from(bytes, (b) => b.toString(16).padStart(2, '0')).join('');
}
