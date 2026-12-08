'use client';

import { useQuery } from '@tanstack/react-query';
import { integrationsApi, type DalatWeatherResponse } from '../../shared/api/integrations';
import { useTranslation } from '../../shared/i18n/hooks';
import { dalatWeatherView } from './dalatWeather';

/**
 * Hồ Tuyền Lâm, Đà Lạt weather and a matching activity, backed by /api/v1/weather/dalat
 * (OpenWeatherMap, cached 1 hour by the backend). Without an API key the backend sends a
 * seasonal estimate, which is labelled as such. Renders nothing while loading or on error.
 */
export function DalatWeatherBanner({ className = '' }: { className?: string }) {
  const { t, lang } = useTranslation();
  const { data } = useQuery<DalatWeatherResponse>({
    queryKey: ['weather', 'dalat'],
    queryFn: () => integrationsApi.getDalatWeather(),
    staleTime: 30 * 60 * 1000,
    retry: false,
  });

  const view = data ? dalatWeatherView(data, lang) : null;
  if (!view) return null;

  return (
    <aside
      aria-label={t(view.live ? 'home.weatherLive' : 'home.weatherEstimate')}
      data-testid="dalat-weather"
      className={`rounded-2xl border border-brand-forest/15 bg-brand-forest-deep/95 px-5 py-4 text-brand-paper shadow-md ${className}`}
    >
      <div className="flex flex-wrap items-center gap-x-5 gap-y-3">
        <div className="flex items-center gap-3">
          <span className="inline-flex h-12 min-w-12 items-center justify-center rounded-full bg-amber-300/15 px-2 font-serif text-lg text-amber-200">
            {view.temperature}
          </span>
          <div>
            <p className="text-xs font-semibold uppercase tracking-[0.18em] text-amber-300">
              Hồ Tuyền Lâm, Đà Lạt · {t(view.live ? 'home.weatherLive' : 'home.weatherEstimate')}
            </p>
            <p className="text-sm text-brand-paper/90">
              {view.condition ? `${view.condition} · ` : ''}
              {t('home.weatherHumidity')} {view.humidity}%
            </p>
          </div>
        </div>
        <p className="max-w-md text-xs leading-relaxed text-brand-paper/75">
          {t('home.weatherSuggestion')}{' '}
          <span className="text-brand-paper">
            {t(view.rainy ? 'home.weatherActivityRain' : 'home.weatherActivityDry')}
          </span>
        </p>
      </div>
    </aside>
  );
}
