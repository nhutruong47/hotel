import { useCallback, useEffect, useRef, useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { integrationsApi, type CaptchaConfig } from '../api/integrations';
import {
    CAPTCHA_HEADER,
    CaptchaUnavailableError,
    createTokenSlot,
    loadTurnstile,
    type TurnstileApi,
} from './turnstile';

export const CAPTCHA_CONFIG_QUERY_KEY = ['captcha', 'config'] as const;

const configQuery = {
    queryKey: CAPTCHA_CONFIG_QUERY_KEY,
    queryFn: integrationsApi.getCaptchaConfig,
    staleTime: 5 * 60 * 1000,
    retry: false,
} as const;

interface UseTurnstileOptions {
    /** Must equal the backend's @RequireCaptcha(action = ...). */
    action: 'register' | 'ai_recommend';
    lang: 'vi' | 'en';
    /** Render the widget only while the guarded form is on screen. */
    active?: boolean;
}

/**
 * Renders Cloudflare Turnstile into `containerRef` when the backend enforces it, and
 * returns `headers()`, which resolves to the header carrying a fresh one-time token
 * (or to no header while Turnstile is off).
 */
export function useTurnstile({ action, lang, active = true }: UseTurnstileOptions) {
    const queryClient = useQueryClient();
    const config = useQuery({ ...configQuery, enabled: active });
    const siteKey = config.data?.enabled ? config.data.siteKey : null;
    const containerRef = useRef<HTMLDivElement>(null);
    const [slot] = useState(createTokenSlot);
    const widgetRef = useRef<{ api: TurnstileApi; id: string } | null>(null);
    /** True once Cloudflare shows this visitor a checkbox; until then the widget takes no space. */
    const [interactive, setInteractive] = useState(false);

    useEffect(() => {
        if (!active || !siteKey) return;
        let cancelled = false;
        loadTurnstile()
            .then((api) => {
                const container = containerRef.current;
                if (cancelled || !container) return;
                const id = api.render(container, {
                    sitekey: siteKey,
                    action,
                    language: lang,
                    theme: 'light',
                    size: 'flexible',
                    appearance: 'interaction-only',
                    'refresh-expired': 'auto',
                    retry: 'auto',
                    callback: (token) => slot.put(token),
                    'expired-callback': () => slot.clear(),
                    'before-interactive-callback': () => setInteractive(true),
                    // Turnstile retries on its own; a submit still waiting times out with a message.
                    'error-callback': () => true,
                });
                if (id) widgetRef.current = { api, id };
            })
            .catch(() => {
                if (!cancelled) slot.fail(new CaptchaUnavailableError('load'));
            });
        return () => {
            cancelled = true;
            const widget = widgetRef.current;
            widgetRef.current = null;
            slot.clear();
            if (widget) widget.api.remove(widget.id);
        };
    }, [active, siteKey, action, lang, slot]);

    const headers = useCallback(async (): Promise<Record<string, string>> => {
        let current: CaptchaConfig;
        try {
            current = await queryClient.ensureQueryData(configQuery);
        } catch {
            return {}; // unknown: let the backend decide (403 CAPTCHA_INVALID if it enforces)
        }
        if (!current.enabled || !current.siteKey) return {};
        const token = await slot.take();
        const widget = widgetRef.current;
        if (widget) widget.api.reset(widget.id); // tokens work once: prepare the next one
        return { [CAPTCHA_HEADER]: token };
    }, [queryClient, slot]);

    return { containerRef, headers, enabled: !!siteKey, interactive };
}
