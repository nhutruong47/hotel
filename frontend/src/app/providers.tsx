'use client';

import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { useState } from 'react';
import { SessionProvider } from '../shared/auth/SessionProvider';
import { RealtimeProvider } from '../shared/realtime/RealtimeProvider';
import { ErrorBoundary } from '../shared/components/ErrorBoundary';
import { SettingsProvider } from '../shared/settings/SettingsContext';
import { useSmoothScroll } from '../hooks/useSmoothScroll';

export function Providers({ children }: { children: React.ReactNode }) {
  useSmoothScroll();
  const [queryClient] = useState(
    () =>
      new QueryClient({
        defaultOptions: {
          queries: {
            retry: 1,
            refetchOnWindowFocus: false,
            staleTime: 30_000,
          },
        },
      })
  );

  return (
    <ErrorBoundary>
      <QueryClientProvider client={queryClient}>
        <SettingsProvider>
          <SessionProvider>
            <RealtimeProvider>
              {children}
            </RealtimeProvider>
          </SessionProvider>
        </SettingsProvider>
      </QueryClientProvider>
    </ErrorBoundary>
  );
}
