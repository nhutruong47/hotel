import { describe, expect, it } from 'vitest';
import { dalatWeatherView } from '../dalatWeather';

const base = {
  location: 'Hồ Tuyền Lâm, Đà Lạt',
  temperatureC: 21.4,
  humidityPercent: 82,
  condition: 'mây rải rác',
  recommendedActivity: '…',
  source: 'openweathermap',
};

describe('dalatWeatherView', () => {
  it('rounds the temperature and marks OpenWeatherMap data as live', () => {
    expect(dalatWeatherView(base, 'vi')).toEqual({
      temperature: '21°C', humidity: 82, live: true, rainy: false, condition: 'mây rải rác',
    });
  });

  it('labels the backend fallback as an estimate, not a measurement', () => {
    expect(dalatWeatherView({ ...base, temperatureC: 18.5, source: 'seasonal_estimate' }, 'vi'))
      .toMatchObject({ temperature: '19°C', live: false });
  });

  it('detects rain in Vietnamese or English descriptions', () => {
    expect(dalatWeatherView({ ...base, condition: 'Mưa nhẹ' }, 'vi')?.rainy).toBe(true);
    expect(dalatWeatherView({ ...base, condition: 'light rain' }, 'vi')?.rainy).toBe(true);
    expect(dalatWeatherView({ ...base, condition: 'Có dông' }, 'vi')?.rainy).toBe(true);
  });

  it('hides the Vietnamese sky description in the English UI', () => {
    expect(dalatWeatherView(base, 'en')?.condition).toBeNull();
  });

  it('shows nothing for a malformed payload', () => {
    expect(dalatWeatherView({ ...base, temperatureC: Number.NaN }, 'vi')).toBeNull();
  });
});
