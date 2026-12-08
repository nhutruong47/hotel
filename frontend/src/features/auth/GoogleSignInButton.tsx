'use client';

import { useEffect, useRef, useState } from 'react';
import { useMutation, useQuery } from '@tanstack/react-query';
import type { ApiError } from '../../shared/api/client';
import { integrationsApi } from '../../shared/api/integrations';
import type { SessionUser } from '../../shared/auth/SessionProvider';
import { googleButtonWidth, googleSignIn, loadGoogleIdentity } from '../../shared/auth/googleIdentity';
import { googleSignInErrorMessage } from './authFlow';

export const OAUTH_PROVIDERS_QUERY_KEY = ['auth', 'oauth-providers'] as const;

interface GoogleSignInButtonProps {
    /** Google's own button label: "Sign in with Google" or "Sign up with Google". */
    text: 'signin_with' | 'signup_with';
    lang: 'vi' | 'en';
    onSignedIn: (user: SessionUser) => void;
    /** Receives a message to show, or null to clear the previous one. */
    onError: (message: string | null) => void;
}

/**
 * "Sign in with Google" (ADR-0013). Renders nothing unless the backend reports a
 * Google client id, and nothing if Google's script cannot load (offline, blocked):
 * the password form keeps working either way.
 */
export function GoogleSignInButton({ text, lang, onSignedIn, onError }: GoogleSignInButtonProps) {
    const isVi = lang === 'vi';
    const containerRef = useRef<HTMLDivElement>(null);
    const [scriptFailed, setScriptFailed] = useState(false);

    const providers = useQuery({
        queryKey: OAUTH_PROVIDERS_QUERY_KEY,
        queryFn: integrationsApi.getOAuthProviders,
        staleTime: 5 * 60 * 1000,
        retry: false,
    });
    const clientId = providers.data?.google ? providers.data.googleClientId : null;

    const { mutate, isPending } = useMutation<SessionUser, ApiError, string>({
        mutationFn: (idToken) => integrationsApi.loginWithGoogle(idToken),
        onMutate: () => onError(null),
        onSuccess: (user) => onSignedIn(user),
        onError: (error) => onError(googleSignInErrorMessage(error, isVi)),
    });

    useEffect(() => {
        if (!clientId) return;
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
                if (!cancelled) setScriptFailed(true);
            });
        return () => {
            cancelled = true;
        };
    }, [clientId, lang, text, mutate]);

    if (!clientId || scriptFailed) return null;

    return (
        <div className="grid gap-4">
            <div className="flex items-center gap-3 text-[11px] font-semibold uppercase tracking-[0.18em] text-brand-ink/45">
                <span aria-hidden="true" className="h-px flex-1 bg-brand-stone" />
                {isVi ? 'hoặc' : 'or'}
                <span aria-hidden="true" className="h-px flex-1 bg-brand-stone" />
            </div>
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
