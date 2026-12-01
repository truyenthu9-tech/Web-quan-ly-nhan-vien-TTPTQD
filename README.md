# Website quản lý tiến độ thu hồi đất

Ứng dụng local gồm React, Spring Cloud Gateway, Auth Service, Project Service, Document & Report Service và PostgreSQL. Xem quyết định nghiệp vụ tạm thời tại [ASSUMPTIONS.md](ASSUMPTIONS.md).

## Frontend trên Windows, backend và PostgreSQL trong Docker

Chạy các lệnh từ thư mục gốc dự án. Docker Desktop dùng Linux containers. Các JAR được build bằng Maven rồi đóng gói thành bốn image dịch vụ.

```powershell
mvn -B -ntp "-Dmaven.repo.local=work/maven-cache" verify
docker compose --env-file work/docker/backend.env up -d --build --wait
npm.cmd ci --prefix web
npm.cmd --prefix web run dev
```

Mở [giao diện React](http://127.0.0.1:5173). Vite gọi Gateway qua cổng 8080. Ba service và PostgreSQL giao tiếp trên mạng Compose. PostgreSQL lưu vào volume `ptqd-land_pgdata` và tệp nhập lưu trong `work/docker/imports`. File `work/docker/backend.env` được tạo từ cấu hình local trên máy trong lần chuyển cụm.

```powershell
docker compose --env-file work/docker/backend.env ps
docker compose --env-file work/docker/backend.env stop
```

## Chạy local trên Windows

Cần PowerShell 7, JDK 25 LTS, Maven 3.9, Node.js 24 và PostgreSQL 18 với công cụ dòng lệnh. Cổng 5173 phục vụ giao diện, 8080 phục vụ Gateway, 8081–8083 dành cho backend và 55432 cho PostgreSQL local.
Đảm bảo `JAVA_HOME` và `PATH` dùng JDK 25 khi build bằng Maven và khởi động backend local.

```powershell
mvn -B -ntp "-Dmaven.repo.local=work/maven-cache" verify
npm.cmd ci --prefix web
npm.cmd --prefix web run build
./ops/local/Start.ps1
```

Mở [giao diện local](http://localhost:5173). Tài khoản Giám đốc và Admin được tạo khi Auth khởi động lần đầu trên database mới. Xem thông tin đăng nhập local trong `work/local/settings.json` trên máy chạy hệ thống. Dữ liệu PostgreSQL nằm trong `%LOCALAPPDATA%/PTQD-MVP/local-pg-55432` để tránh lỗi đường dẫn Unicode của chương trình PostgreSQL trên Windows. Các log ứng dụng nằm trong `work/local`.

```powershell
node tests/integration/smoke.mjs
node web/tests/browser.mjs
node tests/integration/runtime-checks.mjs
node tests/integration/restore-db.mjs
./ops/local/Stop.ps1
```

Chạy bộ kiểm thử trình duyệt sau smoke để có báo cáo và dữ liệu giả lập hiển thị. Dùng Chrome hoặc Edge đã cài. Có thể truyền đường dẫn trình duyệt qua `PTQD_CHROME`. Trên Windows, dừng cụm bằng `Stop.ps1` trước khi build lại JAR.

Xem quy trình sao lưu và diễn tập phục hồi tại [local-recovery.md](ops/runbooks/local-recovery.md).
