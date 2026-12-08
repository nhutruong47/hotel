'use client';

import { useQuery } from '@tanstack/react-query';
import { integrationsApi, type DalatWeatherResponse } from '../../shared/api/integrations';

/**
 * Live Hồ Tuyền Lâm, Đà Lạt weather & curated experience widget backed by /api/v1/weather/dalat.
 */
export function DalatWeatherBanner() {
  const { data } = useQuery<DalatWeatherResponse>({
    queryKey: ['weather', 'dalat'],
    queryFn: () => integrationsApi.getDalatWeather(),
    staleTime: 30 * 60 * 1000,
  });

  if (!data) return null;

  return (
    <div className="rounded-2xl border border-brand-forest/15 bg-brand-forest-deep/95 px-5 py-4 text-brand-paper shadow-md">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-3">
          <span className="inline-flex h-10 w-10 items-center justify-center rounded-full bg-amber-300/15 font-serif text-lg text-amber-200">
            {data.temperatureC}°C
          </span>
          <div>
            <p className="text-xs font-semibold uppercase tracking-[0.18em] text-amber-300">
              {data.location}
            </p>
            <p className="text-sm text-brand-paper/90">
              {data.condition} · Độ ẩm {data.humidityPercent}%
            </p>
          </div>
        </div>
        <p className="max-w-md text-xs leading-relaxed text-brand-paper/75">
          Gợi ý hôm nay: <span className="text-brand-paper">{data.recommendedActivity}</span>
        </p>
      </div>
    </div>
  );
}
