'use client';

import { useQuery } from '@tanstack/react-query';
import { integrationsApi, type NearbyLandmarksResponse } from '../../shared/api/integrations';

/**
 * Nearby landmarks & Google Maps / Goong directions card backed by /api/v1/maps/villas/{roomId}/nearby.
 */
export function NearbyLandmarksCard({ roomId }: { roomId: number | string }) {
  const { data } = useQuery<NearbyLandmarksResponse>({
    queryKey: ['maps', 'nearby', roomId],
    queryFn: () => integrationsApi.getVillaNearby(roomId),
    staleTime: 60 * 60 * 1000,
    enabled: !!roomId,
  });

  if (!data || !data.landmarks?.length) return null;

  return (
    <div className="rounded-3xl border border-brand-forest/15 bg-white p-6 shadow-sm">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <p className="text-[0.68rem] font-semibold uppercase tracking-[0.2em] text-brand-forest/65">
            Vị trí &amp; Chỉ đường
          </p>
          <h3 className="mt-1 font-serif text-xl font-medium text-brand-forest">
            Điểm đến quanh khu nghỉ dưỡng
          </h3>
        </div>
        <a
          href={data.directionsUrl}
          target="_blank"
          rel="noopener noreferrer"
          className="inline-flex items-center gap-2 rounded-full bg-brand-forest px-4 py-2 text-xs font-semibold uppercase tracking-wider text-white transition hover:bg-brand-forest-deep"
        >
          Mở chỉ đường →
        </a>
      </div>

      <ul className="mt-4 grid gap-3 sm:grid-cols-2">
        {data.landmarks.map((item) => (
          <li
            key={item.name}
            className="flex items-center justify-between gap-3 rounded-2xl border border-brand-forest/10 bg-brand-paper/40 px-4 py-3"
          >
            <div className="min-w-0">
              <p className="truncate text-sm font-semibold text-brand-ink">{item.name}</p>
              <p className="text-xs text-brand-ink/60">{item.category ?? item.vicinity ?? 'Đà Lạt'}</p>
            </div>
            {item.distanceKm != null && (
              <div className="shrink-0 text-right">
                <p className="font-mono text-xs font-semibold text-brand-forest">{item.distanceKm} km</p>
                {item.driveMinutes != null && (
                  <p className="text-[0.68rem] text-brand-ink/55">~{item.driveMinutes} phút</p>
                )}
              </div>
            )}
          </li>
        ))}
      </ul>
    </div>
  );
}
