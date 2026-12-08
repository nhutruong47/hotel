import type { DalatWeatherResponse } from '../../shared/api/integrations';

export type DalatWeatherView = {
  /** Whole degrees: "21.4" does not fit the badge and suggests false precision. */
  temperature: string;
  humidity: number;
  /** Measured by OpenWeatherMap; anything else is the backend's seasonal estimate. */
  live: boolean;
  rainy: boolean;
  /** OpenWeatherMap describes the sky in Vietnamese; shown only in the Vietnamese UI. */
  condition: string | null;
};

export function dalatWeatherView(data: DalatWeatherResponse, lang: string): DalatWeatherView | null {
  const temp = Number(data.temperatureC);
  if (!Number.isFinite(temp)) return null;
  const condition = (data.condition ?? '').trim();
  const lower = condition.toLowerCase();
  return {
    temperature: `${Math.round(temp)}°C`,
    humidity: Math.round(Number(data.humidityPercent) || 0),
    live: data.source === 'openweathermap',
    rainy: lower.includes('mưa') || lower.includes('rain') || lower.includes('dông'),
    condition: lang === 'vi' && condition ? condition : null,
  };
}
