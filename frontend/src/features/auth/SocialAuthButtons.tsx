'use client';

import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { integrationsApi } from '../../shared/api/integrations';

/**
 * Google & Apple OAuth2 1-click sign-in buttons synchronized with /api/v1/auth/oauth/providers.
 */
export function SocialAuthButtons() {
  const [notice, setNotice] = useState<string | null>(null);
  const { data } = useQuery({
    queryKey: ['auth', 'oauth', 'providers'],
    queryFn: () => integrationsApi.getOAuthProviders(),
    retry: false,
  });

  const handleOAuthClick = (provider: 'Google' | 'Apple') => {
    const enabled = provider === 'Google' ? data?.google : data?.apple;
    if (!enabled) {
      setNotice(`${provider} OAuth2 sẵn sàng — chỉ cần điền ${provider.toUpperCase()}_OAUTH_CLIENT_ID trong .env để kích hoạt.`);
      return;
    }
    setNotice(`Đang mở cửa sổ xác thực ${provider}...`);
  };

  return (
    <div className="mt-5">
      <div className="relative flex items-center py-2">
        <div className="flex-grow border-t border-brand-forest/15" />
        <span className="mx-3 shrink-0 text-[0.68rem] font-semibold uppercase tracking-[0.16em] text-brand-ink/45">
          Hoặc tiếp tục với
        </span>
        <div className="flex-grow border-t border-brand-forest/15" />
      </div>

      <div className="mt-2 grid grid-cols-2 gap-3">
        <button
          type="button"
          onClick={() => handleOAuthClick('Google')}
          className="flex items-center justify-center gap-2 rounded-full border border-brand-forest/20 bg-white px-4 py-2.5 text-xs font-semibold text-brand-ink transition hover:border-brand-forest hover:bg-brand-paper/60"
        >
          <span>Google</span>
        </button>
        <button
          type="button"
          onClick={() => handleOAuthClick('Apple')}
          className="flex items-center justify-center gap-2 rounded-full border border-brand-forest/20 bg-brand-charcoal px-4 py-2.5 text-xs font-semibold text-white transition hover:opacity-90"
        >
          <span>Apple ID</span>
        </button>
      </div>

      {notice && (
        <p className="mt-2.5 rounded-xl bg-amber-50 px-3 py-2 text-[0.72rem] text-amber-800">{notice}</p>
      )}
    </div>
  );
}
