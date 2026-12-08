'use client';

import { useEffect, useState } from 'react';
import { useMutation } from '@tanstack/react-query';
import type { ApiError } from '../../shared/api/client';
import { integrationsApi } from '../../shared/api/integrations';
import type { SessionUser } from '../../shared/auth/SessionProvider';
import {
    appleFullName,
    appleSignInFailure,
    loadAppleId,
    randomState,
    type AppleAuth,
    type AppleSignInResponse,
} from '../../shared/auth/appleIdentity';
import { appleRedirectUri, oauthSignInErrorMessage } from './authFlow';

interface AppleSignInButtonProps {
    /** Apple Services ID from GET /auth/oauth/providers. */
    clientId: string;
    mode: 'signin' | 'signup';
    lang: 'vi' | 'en';
    onSignedIn: (user: SessionUser) => void;
    /** Receives a message to show, or null to clear the previous one. */
    onError: (message: string | null) => void;
    /** Apple's script or the nonce could not be loaded: hide the button. Must be stable. */
    onUnavailable: () => void;
}

interface Prepared {
    auth: AppleAuth;
    state: string;
}

/** Backend nonces live 10 minutes (OAuthNonceStore.TTL); renew a little earlier. */
const APPLE_NONCE_REFRESH_MS = 9 * 60 * 1000;

const LABELS = {
    vi: { signin: 'Đăng nhập bằng Apple', signup: 'Đăng ký bằng Apple', busy: 'Đang đăng nhập bằng Apple…' },
    en: { signin: 'Sign in with Apple', signup: 'Sign up with Apple', busy: 'Signing in with Apple…' },
} as const;

/**
 * "Sign in with Apple" (ADR-0013), drawn to Apple's guidelines (white, black outline,
 * Apple logo) at the same size as Google's button.
 *
 * Each attempt is prepared before the click: a one-time nonce from the backend and
 * `AppleID.auth.init`. Safari only opens a popup from the click handler itself, not
 * after an awaited request, so `signIn()` runs synchronously on click.
 */
export function AppleSignInButton({ clientId, mode, lang, onSignedIn, onError, onUnavailable }: AppleSignInButtonProps) {
    const isVi = lang === 'vi';
    const labels = LABELS[lang];
    const [prepared, setPrepared] = useState<Prepared | null>(null);
    const [opening, setOpening] = useState(false);
    /** Bumped after every attempt: a nonce works once, so the next click needs a new one. */
    const [round, setRound] = useState(0);

    const { mutate, isPending } = useMutation<SessionUser, ApiError, { idToken: string; fullName?: string }>({
        mutationFn: ({ idToken, fullName }) => integrationsApi.loginWithApple(idToken, fullName),
        onSuccess: (user) => onSignedIn(user),
        onError: (error) => {
            onError(oauthSignInErrorMessage(error, isVi, 'Apple'));
            setRound((r) => r + 1);
        },
    });

    useEffect(() => {
        let cancelled = false;
        setPrepared(null);
        Promise.all([loadAppleId(), integrationsApi.getOAuthNonce()])
            .then(([auth, { nonce }]) => {
                if (cancelled) return;
                const state = randomState();
                auth.init({
                    clientId,
                    scope: 'name email',
                    redirectURI: appleRedirectUri(window.location.origin),
                    state,
                    nonce,
                    usePopup: true,
                });
                setPrepared({ auth, state });
            })
            .catch(() => {
                if (!cancelled) onUnavailable();
            });
        return () => {
            cancelled = true;
        };
    }, [clientId, round, onUnavailable]);

    // A guest may leave the page open: fetch a fresh nonce before this one expires, but
    // only while the tab is visible, so a forgotten background tab stays quiet.
    useEffect(() => {
        if (!prepared) return;
        const renew = () => {
            if (document.hidden) return;
            document.removeEventListener('visibilitychange', renew);
            setRound((r) => r + 1);
        };
        const timer = window.setTimeout(() => {
            document.addEventListener('visibilitychange', renew);
            renew();
        }, APPLE_NONCE_REFRESH_MS);
        return () => {
            window.clearTimeout(timer);
            document.removeEventListener('visibilitychange', renew);
        };
    }, [prepared]);

    const handleClick = () => {
        if (!prepared || opening || isPending) return;
        onError(null);
        setOpening(true);
        let popup: Promise<AppleSignInResponse>;
        try {
            popup = prepared.auth.signIn();
        } catch (error) {
            popup = Promise.reject(error);
        }
        popup
            .then((response) => {
                const { id_token: idToken, state } = response?.authorization ?? {};
                if (!idToken || state !== prepared.state) {
                    throw Object.assign(new Error('Apple sign-in state mismatch'), { error: 'state_mismatch' });
                }
                mutate({ idToken, fullName: appleFullName(response.user, lang) });
            })
            .catch((error: unknown) => {
                const failure = appleSignInFailure(error);
                if (failure === 'popup_blocked') {
                    onError(oauthSignInErrorMessage({ code: 'POPUP_BLOCKED' }, isVi, 'Apple'));
                } else if (failure === 'failed') {
                    onError(oauthSignInErrorMessage(null, isVi, 'Apple'));
                }
                setRound((r) => r + 1);
            })
            .finally(() => setOpening(false));
    };

    const busy = opening || isPending;
    return (
        <div className="grid gap-2">
            <button
                type="button"
                data-testid="apple-signin-button"
                onClick={handleClick}
                disabled={!prepared || busy}
                aria-busy={busy}
                className="mx-auto inline-flex h-10 w-full min-w-[200px] max-w-[400px] items-center justify-center gap-2 rounded-full border border-black bg-white px-4 text-[15px] font-medium text-black transition hover:bg-neutral-50 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-black disabled:cursor-not-allowed disabled:opacity-60"
                style={{ fontFamily: '-apple-system, BlinkMacSystemFont, "Segoe UI", system-ui, sans-serif' }}
            >
                <svg aria-hidden="true" viewBox="0 0 24 24" className="h-[18px] w-[18px] shrink-0" fill="currentColor">
                    <path d="M12.152 6.896c-.948 0-2.415-1.078-3.96-1.04-2.04.027-3.91 1.183-4.961 3.014-2.117 3.675-.546 9.103 1.519 12.09 1.013 1.454 2.208 3.09 3.792 3.039 1.52-.065 2.09-.987 3.935-.987 1.831 0 2.35.987 3.96.948 1.637-.026 2.676-1.48 3.676-2.948 1.156-1.688 1.636-3.325 1.662-3.415-.039-.013-3.182-1.221-3.22-4.857-.026-3.04 2.48-4.494 2.597-4.559-1.429-2.09-3.623-2.324-4.39-2.376-2-.156-3.675 1.09-4.61 1.09zM15.53 3.83c.843-1.012 1.4-2.427 1.245-3.83-1.207.052-2.662.805-3.532 1.818-.78.896-1.454 2.338-1.273 3.714 1.338.104 2.715-.688 3.559-1.701" />
                </svg>
                <span>{labels[mode]}</span>
            </button>
            {isPending ? (
                <p className="text-center text-xs text-brand-ink/60" role="status">
                    {labels.busy}
                </p>
            ) : null}
        </div>
    );
}
