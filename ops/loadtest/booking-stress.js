import http from 'k6/http';
import { check, sleep } from 'k6';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';

export const options = {
  scenarios: {
    browse_and_integrations: {
      executor: 'ramping-vus',
      startVUs: 5,
      stages: [
        { duration: '20s', target: 30 },
        { duration: '40s', target: 60 },
        { duration: '20s', target: 0 },
      ],
    },
  },
  thresholds: {
    http_req_duration: ['p(95)<500', 'p(99)<1200'],
    http_req_failed: ['rate<0.01'],
  },
};

export default function () {
  // 1. Public Villa Catalog
  const roomsRes = http.get(`${BASE_URL}/api/v1/rooms`);
  check(roomsRes, {
    'rooms status 200': (r) => r.status === 200,
  });

  // 2. Live FX Exchange Rates (cached)
  const fxRes = http.get(`${BASE_URL}/api/v1/currency/rates`);
  check(fxRes, {
    'fx rates status 200': (r) => r.status === 200,
    'fx has USD': (r) => r.body && r.body.includes('USD'),
  });

  // 3. Da Lat Weather API (cached)
  const weatherRes = http.get(`${BASE_URL}/api/v1/weather/dalat`);
  check(weatherRes, {
    'weather status 200': (r) => r.status === 200,
  });

  // 4. Nearby Landmarks Maps API
  const mapsRes = http.get(`${BASE_URL}/api/v1/maps/villas/1/nearby`);
  check(mapsRes, {
    'maps status 200': (r) => r.status === 200,
  });

  sleep(0.5);
}
