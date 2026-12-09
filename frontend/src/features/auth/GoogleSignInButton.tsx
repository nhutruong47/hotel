'use client';

import { useEffect, useRef } from 'react';
import { useMutation } from '@tanstack/react-query';
import type { ApiError } from '../../shared/api/client';
import { integrationsApi } from '../../shared/api/integrations';
import type { SessionUser } from '../../shared/auth/SessionProvider';
import { googleButtonWidth, googleSignIn, loadGoogleIdentity } from '../../shared/auth/googleIdentity';
import type { OAuthFailure } from './authFlow';

interface GoogleSignInButtonProps {
    /** Public OAuth client id from GET /auth/oauth/providers. */
    clientId: string;
    /** Google's own button label: "Sign in with Google" or "Sign up with Google". */
    text: 'signin_with' | 'signup_with';
    lang: 'vi' | 'en';
    onSignedIn: (user: SessionUser) => void;
    /** Receives the failure to show (worded by the page, so it follows VI/EN), or null to clear it. */
    onError: (failure: OAuthFailure | null) => void;
    /** Google's script could not load (offline, blocked): hide the button. Must be stable. */
    onUnavailable: () => void;
}

/** "Sign in with Google" (ADR-0013), rendered by Google Identity Services in popup mode. */
export function GoogleSignInButton({ clientId, text, lang, onSignedIn, onError, onUnavailable }: GoogleSignInButtonProps) {
    const isVi = lang === 'vi';
    const containerRef = useRef<HTMLDivElement>(null);

    const { mutate, isPending } = useMutation<SessionUser, ApiError, string>({
        mutationFn: (idToken) => integrationsApi.loginWithGoogle(idToken),
        onMutate: () => onError(null),
        onSuccess: (user) => onSignedIn(user),
        onError: (error) => onError({ error, provider: 'Google' }),
    });

    useEffect(() => {
        let cancelled = false;
        loadGoogleIdentity()
            .then((id) => {
                const container = containerRef.current;
                if (cancelled || !container) return;
                googleSignIn.init(id, clientId, (credential) => mutate(credential));
                container.replaceChildren();
                id.renderButton(container, {
                    type: 'standard',
                    theme: 'outline',
                    size: 'large',
                    shape: 'pill',
                    text,
                    logo_alignment: 'center',
                    locale: lang,
                    width: googleButtonWidth(container.clientWidth),
                });
            })
            .catch(() => {
                if (!cancelled) onUnavailable();
            });
        return () => {
            cancelled = true;
        };
    }, [clientId, lang, text, mutate, onUnavailable]);

    return (
        <div className="grid gap-2">
            <div
                ref={containerRef}
                data-testid="google-signin-button"
                className="flex min-h-11 w-full justify-center"
                aria-busy={isPending}
            />
            {isPending ? (
                <p className="text-center text-xs text-brand-ink/60" role="status">
                    {isVi ? 'Đang đăng nhập bằng Google…' : 'Signing in with Google…'}
                </p>
            ) : null}
        </div>
    );
}
