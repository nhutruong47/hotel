# Deployment Guide — Nhu Villas trên một VPS (Docker Compose)

- **Quyết định**: [ADR-0007](../adr/0007-docker-compose-vps-deployment.md) (Compose trên VPS) và [ADR-0011](../adr/0011-observability-stack.md) (giám sát)
- **Phạm vi**: dev (laptop), staging và production. Production và staging dùng cùng topology.
- **Vận hành hằng ngày**: xem [runbook.md](runbook.md)

## 1. Kiến trúc triển khai

```mermaid
flowchart LR
  U[Khách / Admin] -->|443 HTTPS| N[nginx 1.27<br/>TLS, headers, rate limit]
  N -->|/| F[frontend<br/>Next.js :3000]
  N -->|/api, /uploads| B[backend<br/>Spring Boot :8080]
  B --> DB[(PostgreSQL 16)]
  B --> R[(Redis 7)]
  B --> MQ[(RabbitMQ 3.13)]
  P[Prometheus] -->|:8081 /actuator/prometheus| B
  P --> PE[postgres-exporter] --> DB
  P -->|:15692| MQ
  P --> NE[node-exporter<br/>+ textfile backup metrics]
  P --> AM[Alertmanager] -->|email| O[Chủ hệ thống]
  G[Grafana] --> P
  BK[backup cron<br/>pg_dump + restore drill] --> DB
  BK -->|metrics| NE
  C[certbot] -.renew.-> N
```

| Thành phần | Có công khai không | Ghi chú |
|---|---|---|
| nginx | 80, 443 | Phần mặt ngoài duy nhất được mở ra Internet |
| backend, frontend, db, redis, rabbitmq | Không | Chỉ nằm trong mạng compose (R-19) |
| Prometheus | `127.0.0.1:9090` | Truy cập qua SSH tunnel |
| Grafana | `127.0.0.1:3001` | Truy cập qua SSH tunnel; đăng ký tài khoản bị tắt |
| Actuator | Port 8081 nội bộ | nginx trả 404 cho `/actuator/*` |

## 2. Các file Compose

| Môi trường | Lệnh | Env file |
|---|---|---|
| dev | `docker compose --env-file .env.dev -f docker-compose.yml -f docker-compose.dev.yml up -d --build` | `.env.dev` (copy từ `.env.dev.example`) |
| staging | `docker compose --env-file .env.staging -f docker-compose.yml -f docker-compose.prod.yml -f docker-compose.staging.yml up -d --build` | `.env.staging` (copy từ `.env.prod.example`, dùng khóa Stripe **test**) |
| prod | `docker compose --env-file .env.prod -f docker-compose.yml -f docker-compose.prod.yml up -d --no-build` | `.env.prod` (copy từ `.env.prod.example`) |

- Mọi secret đều bắt buộc; thiếu biến nào thì Compose dừng kèm thông báo.
- Các file `.env.dev/.env.staging/.env.prod` nằm trong `.gitignore`.
- CI kiểm chứng cả ba tổ hợp bằng `docker compose config`, và chặn trường hợp service dữ liệu bị publish port ở prod (job `infra-validate`).

## 3. Chuẩn bị VPS (một lần)

**Khuyến nghị cấu hình**: 4 vCPU, 8 GB RAM, 80 GB SSD, Ubuntu 24.04 LTS. Giới hạn tài nguyên trong `docker-compose.prod.yml` cộng lại khoảng 5,3 GB.

1. Tạo user `deploy` (không phải root), đăng nhập SSH bằng key, tắt đăng nhập bằng mật khẩu.
2. Cài Docker Engine và Compose plugin theo hướng dẫn chính thức. Thêm user `deploy` vào nhóm `docker`.
3. Bật firewall: chỉ mở `22/tcp` (nên giới hạn theo IP quản trị), `80/tcp` và `443/tcp`:
   ```bash
   sudo ufw default deny incoming && sudo ufw allow 22/tcp && sudo ufw allow 80,443/tcp && sudo ufw enable
   ```
4. Trỏ DNS `A`/`AAAA` của tên miền (ví dụ `nhuvillas.vn`) về IP của VPS.
5. Clone repo và cấu hình:
   ```bash
   sudo mkdir -p /srv/nhu-villas/backups && sudo chown -R deploy: /srv/nhu-villas
   git clone https://github.com/nhutruong47/hotel.git /srv/nhu-villas/app && cd /srv/nhu-villas/app
   cp .env.prod.example .env.prod && chmod 600 .env.prod   # điền mọi biến REQUIRED
   cp ops/alertmanager/alertmanager.yml.example ops/alertmanager/alertmanager.yml   # điền SMTP và người nhận
   ```
6. Đăng nhập GHCR, cần nếu package ở chế độ private: `echo <PAT có quyền read:packages> | docker login ghcr.io -u <user> --password-stdin`.

## 4. Lần triển khai đầu tiên (TLS)

```bash
cd /srv/nhu-villas/app
export $(grep -E '^SERVER_NAME=' .env.prod | xargs)
# 1) Chứng chỉ tạm để nginx khởi động được
sh ops/nginx/init-dummy-cert.sh "$SERVER_NAME" ./ops/certbot/conf
# 2) Khởi động stack (lần đầu chưa có backup cũ; backup chạy ngay khi container backup start)
REGISTRY=ghcr.io/<owner> sh ops/deploy/deploy.sh <commit-sha-trên-main>
# 3) Xin chứng chỉ thật rồi reload nginx
rm -rf ./ops/certbot/conf/live/$SERVER_NAME
docker compose --env-file .env.prod -f docker-compose.yml -f docker-compose.prod.yml run --rm --entrypoint certbot certbot \
  certonly --webroot -w /var/www/certbot -d "$SERVER_NAME" --email <email> --agree-tos --no-eff-email
docker compose --env-file .env.prod -f docker-compose.yml -f docker-compose.prod.yml exec nginx nginx -s reload
```

Sau đó:
- Container `certbot` tự gia hạn chứng chỉ mỗi 12 giờ. nginx reload mỗi 6 giờ (`ops/nginx/40-reload-certificates.sh`).
- Kiểm tra TLS và header bằng `curl -sI https://$SERVER_NAME`: phải có `strict-transport-security`, `x-frame-options: DENY` và `content-security-policy-report-only`.
- Kiểm tra mặt ngoài: `curl -s https://$SERVER_NAME/actuator/health` phải trả **404**.

## 5. Quy trình release (CI/CD)

1. Mở PR vào `develop`. CI chạy backend (unit + IT trên PostgreSQL), frontend, gitleaks, `infra-validate` và build image.
2. Merge `develop → main`. CI build và **push** `ghcr.io/<owner>/hotel-backend:<sha>` và `hotel-frontend:<sha>` (kèm tag `latest`).
3. Vào **Actions → Deploy → Run workflow**, nhập `image_tag` là SHA đầy đủ của commit trên `main`.
   - Workflow chạy trong GitHub Environment `production`. Hãy bật *Required reviewers* để mỗi lần deploy đều phải có người duyệt.
   - Secrets cần khai báo trong environment: `VPS_HOST`, `VPS_USER`, `VPS_SSH_KEY`, `VPS_KNOWN_HOSTS` (lấy từ `ssh-keyscan -H <host>`), `VPS_APP_DIR` (ví dụ `/srv/nhu-villas/app`).
4. `ops/deploy/deploy.sh` lần lượt: backup trước khi deploy, `pull`, `up -d`, đợi backend `healthy`. Nếu backend không lên được thì **tự rollback image** về bản trước.

Lưu ý: migration DB **không** tự rollback. Trước mỗi release có migration mới, chạy thử trên bản restore (§7 và [p2-release-notes.md](p2-release-notes.md)).

## 6. Giám sát

| Việc | Cách làm |
|---|---|
| Mở Grafana | `ssh -L 3001:127.0.0.1:3001 deploy@vps`, rồi vào http://localhost:3001 (user `admin`, mật khẩu `GRAFANA_ADMIN_PASSWORD`). Dashboard "Nhu Villas — Overview" |
| Mở Prometheus | `ssh -L 9090:127.0.0.1:9090 deploy@vps`, rồi vào http://localhost:9090/alerts |
| Đọc log | `docker compose ... logs -f backend`. Backend ghi JSON ECS mỗi dòng một object, có `requestId`. nginx ghi JSON có `request_id`, cùng giá trị với header `X-Request-Id` |
| Xoay vòng log | Driver `json-file`: 20 MB × 5 file cho mỗi container |

Các alert và cách xử lý được liệt kê trong [runbook.md](runbook.md).

### Realtime (WebSocket)

Realtime chạy qua `wss://<domain>/api/v1/ws` (ADR-0012). Không có service mới:
- nginx có sẵn `location = /api/v1/ws` (header Upgrade, giới hạn 10 socket mỗi IP).
- Backend dùng broker in-memory.

| Biến | Mặc định | Ghi chú |
|---|---|---|
| `APP_CORS_ALLOWED_ORIGINS` | (bắt buộc ở prod) | Cũng là danh sách Origin được phép mở WebSocket. Phải chứa `https://<domain>` |
| `APP_REALTIME_ENABLED` | `true` | `false` để tắt endpoint ở backend |
| `NEXT_PUBLIC_REALTIME_ENABLED` | `true` | Build arg của frontend. `false` để client không kết nối |
| `NEXT_PUBLIC_REALTIME_URL` | trống (cùng origin) | Chỉ đặt khi frontend và backend ở hai domain khác nhau, ví dụ `wss://api.example.com/api/v1/ws` |

**Ràng buộc**: chỉ chạy **một** container backend khi realtime đang bật (R-28). Theo dõi số kết nối bằng metric `hotel_realtime_sessions`.

### Tích hợp bên ngoài (ADR-0013)

Ở prod, `APP_INTEGRATIONS_SANDBOX_ENABLED=false` (mặc định). Tích hợp nào chưa đủ biến môi trường sẽ trả **503 `INTEGRATION_NOT_CONFIGURED`**. Không có link thanh toán, PIN hay hóa đơn giả. Mọi biến dưới đây đã được `docker-compose.yml` chuyển vào container backend. Xem trạng thái từng tích hợp ở `GET /api/v1/admin/integrations/status` (tab Integrations trong trang admin).

| Tích hợp | Biến bắt buộc | Việc cần làm ngoài `.env` |
|---|---|---|
| VNPay | `VNPAY_TMN_CODE`, `VNPAY_HASH_SECRET`, `VNPAY_PAY_URL=https://pay.vnpay.vn/vpcpay.html` | Khai báo IPN URL `https://<domain>/api/v1/payments/webhook/vnpay` trong cổng merchant VNPay. Khách được đưa về `APP_BASE_URL` + `/booking/success`, nên `APP_BASE_URL` phải là domain của frontend |
| MoMo | `MOMO_PARTNER_CODE`, `MOMO_ACCESS_KEY`, `MOMO_SECRET_KEY`, `MOMO_ENDPOINT` (prod: `https://payment.momo.vn/...`); tùy chọn `MOMO_MIN_EXPIRE_MINUTES` (mặc định 1) | IPN URL được gửi kèm mỗi giao dịch: `APP_BASE_URL` + `/api/v1/payments/webhook/momo`, nên `APP_BASE_URL` phải là domain https public. Link MoMo hết hạn cùng hold. Thử ở sandbox trước: nếu audit log có `MOMO create_payment FAILED` kèm `resultCode` khi còn ít phút giữ chỗ, đặt `MOMO_MIN_EXPIRE_MINUTES=10` |
| VietQR | `VIETQR_BANK_ID`, `VIETQR_ACCOUNT_NO`, `VIETQR_ACCOUNT_NAME` | Đối soát vẫn qua SePay như cũ: thiếu webhook SePay thì chuyển khoản không tự xác nhận, lễ tân phải xác nhận tay. Thiếu `VIETQR_ACCOUNT_NO` thì prod không hiện VietQR |
| Google / Apple | `GOOGLE_OAUTH_CLIENT_ID`, `APPLE_OAUTH_CLIENT_ID` (Services ID) | Google Cloud Console: OAuth client loại Web application, **Authorized JavaScript origins** = `https://<domain>` (không cần redirect URI). Apple Developer: **Services ID** bật Sign in with Apple, Domains = `<domain>`, Return URLs = `https://<domain>/login` (Apple không nhận `localhost`). Đăng ký domain gửi email ở mục *Sign in with Apple for Email Communication* (Apple kiểm tra SPF), nếu không email gửi tới địa chỉ ẩn `@privaterelay.appleid.com` sẽ bị trả lại. Frontend tự lấy hai client id qua `/auth/oauth/providers`, không cần build arg. Backend phải ra được `www.googleapis.com` và `appleid.apple.com` (tải JWKS). nginx gửi `Cross-Origin-Opener-Policy: same-origin-allow-popups` để popup Google/Apple trả kết quả về trang |
| Khóa thông minh | `SMARTLOCK_PROVIDER=ttlock`, `TTLOCK_CLIENT_ID`, `TTLOCK_ACCESS_TOKEN` (máy chủ ngoài EU: `TTLOCK_BASE_URL`, mặc định `https://euapi.ttlock.com`) | Gán lockId TTLock cho từng villa: `UPDATE rooms SET smart_lock_device_id = '<lockId>' WHERE id = <villa>;`. Villa chưa gán trả 409 `SMARTLOCK_DEVICE_MISSING` |
| Hóa đơn điện tử | `EINVOICE_PROVIDER`, `EINVOICE_API_URL`, `EINVOICE_API_TOKEN` | Chỉ xuất cho booking đã thanh toán |
| eKYC | `EKYC_PROVIDER`, `EKYC_API_KEY` | — |
| Lịch OTA | `OTA_ICAL_SYNC_MS` (mặc định 15 phút) | URL iCal phải là `https` và trỏ ra IP public; URL nội bộ bị từ chối |
| Email Resend | `EMAIL_PROVIDER=resend`, `RESEND_API_KEY`, `RESEND_WEBHOOK_SECRET` | Webhook `https://<domain>/api/v1/webhooks/email/resend`. Thiếu key thì tự dùng SMTP |
| Lưu ảnh S3 | `STORAGE_PROVIDER=s3`, `S3_*`, `CDN_BASE_URL` | Kiểm tra ảnh upload hiển thị đúng ở staging trước khi bật ở prod |
| Cảnh báo vận hành | `OPS_ALERT_ENABLED=true` + `TELEGRAM_BOT_TOKEN`/`TELEGRAM_CHAT_ID` hoặc `SLACK_WEBHOOK_URL` | Nhận cảnh báo `VNPAY_MISMATCH`, `MOMO_LATE_PAYMENT`… |
| Turnstile | `TURNSTILE_ENABLED=true`, `TURNSTILE_SITE_KEY`, `TURNSTILE_SECRET_KEY` | Cloudflare dashboard → Turnstile → Add widget, chế độ **Managed**, Hostnames = `<domain>`. Thiếu một trong ba biến thì backend không kiểm tra (log cảnh báo). Frontend tự lấy site key qua `/captcha/config`, không cần build arg. Đăng ký và trợ lý AI cần token; khách có trình chặn quảng cáo chặn Cloudflare sẽ được nhắc tắt trình chặn |

**Kiểm tra sau deploy**: tạo một booking thử, trả bằng VNPay/MoMo với số tiền nhỏ ở môi trường sandbox của cổng (staging). Booking phải chuyển `PAID`. Gửi lại cùng IPN thì không có payment thứ hai.

## 7. Backup và khôi phục

| Hạng mục | Giá trị |
|---|---|
| Lịch | `pg_dump` hằng ngày lúc 02:15; restore drill ngày 1 hằng tháng lúc 03:30 (container `backup`) |
| Nơi lưu | `BACKUP_HOST_DIR` (mặc định `/srv/nhu-villas/backups`), giữ `BACKUP_RETENTION_DAYS` ngày (14), mỗi file kèm checksum `.sha256` |
| Off-site | `BACKUP_OFFSITE_CMD`, ví dụ `rclone`. **Rất nên bật**: nếu VPS hỏng thì mất cả backup cục bộ |
| Giám sát | Alert `BackupMissing` khi quá 26 giờ không có backup thành công (RPO 24 giờ) |
| Chạy drill thủ công | `docker compose ... exec backup sh -c '. /etc/backup.env && sh /ops/backup/restore-drill.sh'` |

Quy trình khôi phục thật (sự cố): [runbook.md#restore-from-backup](runbook.md#restore-from-backup).

## 8. Render/Vercel (hiện trạng) → VPS

- Dockerfile backend vẫn giữ tham số JVM cho container 512 MB, nên bản deploy Render hiện tại **không bị ảnh hưởng**. Compose trên VPS ghi đè bằng `JAVA_OPTS=-XX:MaxRAMPercentage=75`.
- Trên Render, actuator chỉ mở `health,info` ở port chính (mặc định `MANAGEMENT_ENDPOINTS`). Prometheus chỉ được mở trên VPS, qua port nội bộ.
- Chuyển hẳn sang VPS:
  1. Dựng VPS theo §3–4 và dùng một subdomain tạm để kiểm thử.
  2. `pg_dump` dữ liệu Render, rồi `pg_restore` vào DB trên VPS.
  3. Đổi DNS sang VPS.
  4. Giữ Render ở chế độ chỉ đọc 48 giờ để có đường lùi.
