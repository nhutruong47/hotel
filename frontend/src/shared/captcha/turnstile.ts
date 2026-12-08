/**
 * Cloudflare Turnstile for forms the backend guards with @RequireCaptcha (ADR-0013):
 * registration and the AI concierge.
 *
 * The widget runs with `appearance: 'interaction-only'`: most visitors never see it, and
 * a visitor Cloudflare is unsure about gets a checkbox in place. Each token works once,
 * so the widget is reset after every use and prepares the next token in the background.
 *
 * Reference: https://developers.cloudflare.com/turnstile/get-started/client-side-rendering/
 */

import { createScriptLoader, type ScriptHost } from '../auth/scriptLoader';

export const TURNSTILE_SRC = 'https://challenges.cloudflare.com/turnstile/v0/api.js?render=explicit';

/** Header the backend reads the token from (CaptchaAspect.TOKEN_HEADER). */
export const CAPTCHA_HEADER = 'X-Captcha-Token';

/** How long a submit waits for a token (a visitor may have to tick the checkbox). */
export const TOKEN_WAIT_MS = 60_000;

export interface TurnstileRenderOptions {
    sitekey: string;
    action?: string;
    language?: string;
    theme?: 'light' | 'dark' | 'auto';
    size?: 'normal' | 'flexible' | 'compact';
    appearance?: 'always' | 'execute' | 'interaction-only';
    'refresh-expired'?: 'auto' | 'manual' | 'never';
    retry?: 'auto' | 'never';
    callback?: (token: string) => void;
    'expired-callback'?: () => void;
    'before-interactive-callback'?: () => void;
    'error-callback'?: (code: string) => boolean | void;
}

export interface TurnstileApi {
    render(container: HTMLElement, options: TurnstileRenderOptions): string | null | undefined;
    reset(widgetId: string): void;
    remove(widgetId: string): void;
}

export interface TurnstileWindow {
    turnstile?: TurnstileApi;
}

export function createTurnstileLoader(win: TurnstileWindow, doc: ScriptHost) {
    return createScriptLoader(TURNSTILE_SRC, () => win.turnstile, doc, 'Cloudflare Turnstile');
}

let browserLoader: (() => Promise<TurnstileApi>) | null = null;

/** Browser-only: call from an effect, never during server rendering. */
export function loadTurnstile(): Promise<TurnstileApi> {
    browserLoader ??= createTurnstileLoader(window as unknown as TurnstileWindow, document as unknown as ScriptHost);
    return browserLoader();
}

/** No token could be obtained: Turnstile did not load, or the visitor did not finish it. */
export class CaptchaUnavailableError extends Error {
    readonly code = 'CAPTCHA_UNAVAILABLE';

    constructor(readonly reason: 'load' | 'timeout') {
        super(reason === 'load' ? 'Cloudflare Turnstile could not load' : 'No Turnstile token in time');
        this.name = 'CaptchaUnavailableError';
    }
}

/**
 * Hands each Turnstile token to exactly one request. A request that arrives before the
 * widget has produced a token waits for it (up to a timeout). A load failure is sticky,
 * so later submits fail at once with a clear message instead of waiting.
 */
export function createTokenSlot() {
    let token: string | null = null;
    let failure: CaptchaUnavailableError | null = null;
    let waiters: Array<{ resolve: (token: string) => void; reject: (error: Error) => void }> = [];

    return {
        put(next: string) {
            failure = null;
            const waiter = waiters.shift();
            if (waiter) waiter.resolve(next);
            else token = next;
        },
        clear() {
            token = null;
        },
        fail(error: CaptchaUnavailableError) {
            failure = error;
            token = null;
            const pending = waiters;
            waiters = [];
            pending.forEach((w) => w.reject(error));
        },
        take(timeoutMs: number = TOKEN_WAIT_MS): Promise<string> {
            if (failure) return Promise.reject(failure);
            if (token) {
                const ready = token;
                token = null;
                return Promise.resolve(ready);
            }
            return new Promise<string>((resolve, reject) => {
                const waiter = {
                    resolve: (value: string) => {
                        clearTimeout(timer);
                        resolve(value);
                    },
                    reject: (error: Error) => {
                        clearTimeout(timer);
                        reject(error);
                    },
                };
                const timer = setTimeout(() => {
                    waiters = waiters.filter((w) => w !== waiter);
                    reject(new CaptchaUnavailableError('timeout'));
                }, timeoutMs);
                waiters.push(waiter);
            });
        },
    };
}

/** Message for a failed guarded request, or null when the failure is not about the captcha. */
export function captchaErrorMessage(error: unknown, isVi: boolean): string | null {
    if (error instanceof CaptchaUnavailableError) {
        return error.reason === 'load'
            ? isVi
                ? 'Không tải được bước xác minh chống bot (Cloudflare). Vui lòng tắt trình chặn quảng cáo hoặc thử lại.'
                : 'The anti-bot check (Cloudflare) could not load. Please disable your ad blocker or try again.'
            : isVi
              ? 'Chưa hoàn tất bước xác minh chống bot. Vui lòng hoàn tất ô xác minh rồi thử lại.'
              : 'The anti-bot check is not finished. Please complete it and try again.';
    }
    const code = typeof error === 'object' && error !== null ? (error as { code?: unknown }).code : undefined;
    if (code === 'CAPTCHA_INVALID') {
        return isVi
            ? 'Xác minh chống bot không thành công. Vui lòng thử lại.'
            : 'The anti-bot check failed. Please try again.';
    }
    return null;
}
