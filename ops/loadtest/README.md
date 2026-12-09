# Nhu Villas — k6 Load & Stress Testing

Kiểm thử hiệu năng và độ chịu tải (Non-Functional Performance Testing chuẩn ISTQB) cho hệ thống Nhu Villas (Catalog, Live FX, Weather, Maps và giới hạn Rate Limiter / HikariCP).

## Chạy nhanh
```bash
# Cài k6: https://k6.io/docs/get-started/installation/
k6 run ops/loadtest/booking-stress.js

# Chạy trỏ tới môi trường Staging
BASE_URL=https://staging.nhuvillas.example.com k6 run ops/loadtest/booking-stress.js
```

## Ngưỡng SLO mục tiêu
- `http_req_duration`: **p95 < 500ms**, **p99 < 1200ms**
- `http_req_failed`: **< 1%**
