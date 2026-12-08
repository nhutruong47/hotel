/**
 * Google Identity Services (GIS) loader for the "Sign in with Google" button.
 *
 * The button runs in popup mode: Google returns an ID token (JWT) to the callback
 * and the backend verifies its signature against Google's JWKS (ADR-0013) before
 * opening a session. No Google SDK is bundled; the script is loaded on demand,
 * only on pages that render the button.
 *
 * Reference: https://developers.google.com/identity/gsi/web/reference/js-reference
 */

export const GOOGLE_IDENTITY_SRC = 'https://accounts.google.com/gsi/client';

export interface GoogleCredentialResponse {
    credential?: string;
    select_by?: string;
}

export interface GoogleIdConfiguration {
    client_id: string;
    callback: (response: GoogleCredentialResponse) => void;
    ux_mode?: 'popup' | 'redirect';
    auto_select?: boolean;
    cancel_on_tap_outside?: boolean;
    itp_support?: boolean;
}

export interface GoogleButtonOptions {
    type?: 'standard' | 'icon';
    theme?: 'outline' | 'filled_blue' | 'filled_black';
    size?: 'large' | 'medium' | 'small';
    text?: 'signin_with' | 'signup_with' | 'continue_with' | 'signin';
    shape?: 'rectangular' | 'pill' | 'circle' | 'square';
    logo_alignment?: 'left' | 'center';
    width?: number;
    locale?: string;
}

export interface GoogleAccountsId {
    initialize(config: GoogleIdConfiguration): void;
    renderButton(parent: HTMLElement, options: GoogleButtonOptions): void;
}

export interface GoogleWindow {
    google?: { accounts?: { id?: GoogleAccountsId } };
}

interface ScriptElement {
    src: string;
    async: boolean;
    defer: boolean;
    onload: ((this: unknown, ev: unknown) => unknown) | null;
    onerror: ((this: unknown, ev: unknown) => unknown) | null;
}

export interface ScriptHost {
    createElement(tag: 'script'): ScriptElement;
    head: { appendChild(node: ScriptElement): unknown };
}

/**
 * Returns a loader that injects the GIS script at most once at a time. A failed load
 * (offline, blocked by an extension) is not cached, so a later call retries.
 */
export function createGoogleIdentityLoader(win: GoogleWindow, doc: ScriptHost) {
    let pending: Promise<GoogleAccountsId> | null = null;

    return function load(): Promise<GoogleAccountsId> {
        const ready = win.google?.accounts?.id;
        if (ready) return Promise.resolve(ready);
        if (pending) return pending;

        pending = new Promise<GoogleAccountsId>((resolve, reject) => {
            const script = doc.createElement('script');
            script.src = GOOGLE_IDENTITY_SRC;
            script.async = true;
            script.defer = true;
            script.onload = () => {
                const id = win.google?.accounts?.id;
                if (id) resolve(id);
                else reject(new Error('Google Identity Services did not initialise'));
            };
            script.onerror = () => reject(new Error('Could not load Google Identity Services'));
            doc.head.appendChild(script);
        }).catch((error: unknown) => {
            pending = null;
            throw error;
        });
        return pending;
    };
}

let browserLoader: (() => Promise<GoogleAccountsId>) | null = null;

/** Browser-only: call from an effect, never during server rendering. */
export function loadGoogleIdentity(): Promise<GoogleAccountsId> {
    browserLoader ??= createGoogleIdentityLoader(
        window as unknown as GoogleWindow,
        document as unknown as ScriptHost,
    );
    return browserLoader();
}

/**
 * GIS keeps a single configuration per page and warns when `initialize` runs twice
 * (React StrictMode, language switch). Initialise once per client id and forward
 * credentials to whichever button registered last.
 */
export function createGoogleSignInController() {
    let initializedFor: string | null = null;
    let listener: ((credential: string) => void) | null = null;

    return {
        init(id: GoogleAccountsId, clientId: string, onCredential: (credential: string) => void) {
            listener = onCredential;
            if (initializedFor === clientId) return;
            id.initialize({
                client_id: clientId,
                callback: (response) => {
                    if (response?.credential) listener?.(response.credential);
                },
                ux_mode: 'popup',
                auto_select: false,
                cancel_on_tap_outside: true,
                itp_support: true,
            });
            initializedFor = clientId;
        },
    };
}

export const googleSignIn = createGoogleSignInController();

/** GIS renders buttons 200–400 px wide; follow the form width within that range. */
export function googleButtonWidth(containerWidth: number): number {
    if (!Number.isFinite(containerWidth) || containerWidth <= 0) return 320;
    return Math.round(Math.min(400, Math.max(200, containerWidth)));
}
