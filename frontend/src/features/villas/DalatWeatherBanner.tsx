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
    <div className="glass-spatial tech-grid-bg rounded-3xl px-6 py-5 text-brand-paper transition duration-500 hover:border-amber-300/50">
      <div className="flex flex-wrap items-center justify-between gap-4">
        <div className="flex items-center gap-4">
          <span className="inline-flex h-12 w-12 items-center justify-center rounded-2xl border border-amber-300/35 bg-amber-300/15 font-serif text-lg text-amber-200 shadow-[0_0_24px_rgba(245,193,108,0.3)]">
            {data.temperatureC}°C
          </span>
          <div>
            <p className="flex items-center gap-2 font-mono text-[0.68rem] font-semibold uppercase tracking-[0.2em] text-amber-300">
              <span className="h-1.5 w-1.5 animate-ping rounded-full bg-emerald-400" />
              {data.location} · LIVE TELEMETRY
            </p>
            <p className="mt-0.5 text-sm text-brand-paper/95">
              {data.condition} · Độ ẩm {data.humidityPercent}%
            </p>
          </div>
        </div>
        <p className="max-w-md rounded-2xl border border-white/10 bg-white/5 px-4 py-2.5 text-xs leading-relaxed text-brand-paper/80 backdrop-blur-md">
          Gợi ý AI hôm nay: <span className="font-medium text-amber-200">{data.recommendedActivity}</span>
        </p>
      </div>
    </div>
  );
}
