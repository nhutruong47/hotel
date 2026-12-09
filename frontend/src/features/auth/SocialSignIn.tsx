'use client';

import { useCallback, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { integrationsApi } from '../../shared/api/integrations';
import type { SessionUser } from '../../shared/auth/SessionProvider';
import { AppleSignInButton } from './AppleSignInButton';
import { GoogleSignInButton } from './GoogleSignInButton';
import type { OAuthFailure } from './authFlow';

export const OAUTH_PROVIDERS_QUERY_KEY = ['auth', 'oauth-providers'] as const;

interface SocialSignInProps {
    mode: 'signin' | 'signup';
    lang: 'vi' | 'en';
    onSignedIn: (user: SessionUser) => void;
    /** Receives the failure to show (worded by the page, so it follows VI/EN), or null to clear it. */
    onError: (failure: OAuthFailure | null) => void;
}

/**
 * The "or" divider and the Google / Apple buttons under the password form (ADR-0013).
 * A provider appears only when the backend reports its client id, and disappears if its
 * script cannot load (offline, blocked by an extension): the password form keeps
 * working either way.
 */
export function SocialSignIn({ mode, lang, onSignedIn, onError }: SocialSignInProps) {
    const [googleDown, setGoogleDown] = useState(false);
    const [appleDown, setAppleDown] = useState(false);
    const markGoogleDown = useCallback(() => setGoogleDown(true), []);
    const markAppleDown = useCallback(() => setAppleDown(true), []);

    const providers = useQuery({
        queryKey: OAUTH_PROVIDERS_QUERY_KEY,
        queryFn: integrationsApi.getOAuthProviders,
        staleTime: 5 * 60 * 1000,
        retry: false,
    });
    const googleClientId = providers.data?.google && !googleDown ? providers.data.googleClientId : null;
    const appleClientId = providers.data?.apple && !appleDown ? providers.data.appleClientId : null;

    if (!googleClientId && !appleClientId) return null;

    return (
        <div className="grid gap-3" data-testid="social-signin">
            <div className="mb-1 flex items-center gap-3 text-[11px] font-semibold uppercase tracking-[0.18em] text-brand-ink/45">
                <span aria-hidden="true" className="h-px flex-1 bg-brand-stone" />
                {lang === 'vi' ? 'hoặc' : 'or'}
                <span aria-hidden="true" className="h-px flex-1 bg-brand-stone" />
            </div>
            {googleClientId ? (
                <GoogleSignInButton
                    clientId={googleClientId}
                    text={mode === 'signup' ? 'signup_with' : 'signin_with'}
                    lang={lang}
                    onSignedIn={onSignedIn}
                    onError={onError}
                    onUnavailable={markGoogleDown}
                />
            ) : null}
            {appleClientId ? (
                <AppleSignInButton
                    clientId={appleClientId}
                    mode={mode}
                    lang={lang}
                    onSignedIn={onSignedIn}
                    onError={onError}
                    onUnavailable={markAppleDown}
                />
            ) : null}
        </div>
    );
}
