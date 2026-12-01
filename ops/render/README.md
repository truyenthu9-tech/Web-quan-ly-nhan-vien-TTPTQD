# Triển khai backend lên Render Free

## Thông số chung

Tạo một Render PostgreSQL và bốn **Web Service** chạy Docker từ repository GitHub trên nhánh `main`. Chọn cùng một region cho database và bốn service. Với từng service, cấu hình:

- **Root Directory:** để trống (repository root).
- **Dockerfile Path:** chọn đúng đường dẫn trong bảng dưới (tính từ repository root).
- **Docker Build Context Directory:** `.` (repository root, cần thiết để Maven đọc root `pom.xml` và cả bốn module POM trong reactor).
- **Health Check Path:** `/actuator/health`.
- **Instance Type:** Free.

| Render service | Dockerfile Path | Port env var |
| --- | --- | --- |
| Auth Service | `ops/render/Dockerfile.auth` | `AUTH_PORT=10000` |
| Project Service | `ops/render/Dockerfile.project` | `PROJECT_PORT=10000` |
| Document Report Service | `ops/render/Dockerfile.drs` | `DRS_PORT=10000` |
| Gateway | `ops/render/Dockerfile.gateway` | `GATEWAY_PORT=10000` |

Dockerfile chạy Maven từ `/src/pom.xml`, chọn module bằng artifactId (`-pl :...`) và thêm parent reactor bằng `-am`. Nhờ vậy mỗi image build đúng module cùng root parent POM, kể cả khi Render build riêng một service. Không đặt Root Directory thành thư mục con của service.

Image chạy Java 21 với heap tối đa 256 MB, metaspace 128 MB, code cache 48 MB, một CPU khả dụng và stack 512 KB; ba service có DB dùng connection pool tối đa 3. DRS giữ thư mục tạm `/app/imports`; filesystem của Free không bền vững.

## PostgreSQL dùng chung, schema tách biệt

Tạo một database Render PostgreSQL. Trong SQL console/connection bằng user có quyền tạo schema, chạy trước khi deploy:

```sql
CREATE SCHEMA IF NOT EXISTS ptqd_auth;
CREATE SCHEMA IF NOT EXISTS ptqd_project;
CREATE SCHEMA IF NOT EXISTS ptqd_drs;
```

Lấy **Internal Database URL** và thông tin kết nối từ Render. Tách URL thành host, port, database, user, password rồi đặt JDBC URL tương ứng (thay placeholder, không giữ nguyên chúng):

```text
AUTH_DB_URL=jdbc:postgresql://HOST:PORT/DATABASE?currentSchema=ptqd_auth
PROJECT_DB_URL=jdbc:postgresql://HOST:PORT/DATABASE?currentSchema=ptqd_project
DRS_DB_URL=jdbc:postgresql://HOST:PORT/DATABASE?currentSchema=ptqd_drs
```

Đặt `AUTH_DB_USER`/`AUTH_DB_PASSWORD`, `PROJECT_DB_USER`/`PROJECT_DB_PASSWORD`, `DRS_DB_USER`/`DRS_DB_PASSWORD` cùng thông tin PostgreSQL. Mỗi service dùng `SPRING_FLYWAY_SCHEMAS` và `SPRING_FLYWAY_DEFAULT_SCHEMA` mang tên schema của chính nó. Migration chạy khi service khởi động.

## Environment Variables theo service

Trong Render Dashboard, thêm từng biến dưới đây. Thay `AUTH_SERVICE.onrender.com`, v.v. bằng hostname công khai thực tế của service sau khi tạo. Các URL phải là HTTPS. Đặt biến `*_BIND_ADDRESS=0.0.0.0` và port `10000` để Render có thể kiểm tra health.

### 1. Auth Service

```text
AUTH_PORT=10000
AUTH_BIND_ADDRESS=0.0.0.0
AUTH_DB_URL=jdbc:postgresql://HOST:PORT/DATABASE?currentSchema=ptqd_auth
AUTH_DB_USER=DATABASE_USER
AUTH_DB_PASSWORD=<Render DB password>
SPRING_FLYWAY_SCHEMAS=ptqd_auth
SPRING_FLYWAY_DEFAULT_SCHEMA=ptqd_auth
SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE=3
PROJECT_URL=https://PROJECT_SERVICE.onrender.com
JWT_SECRET=<base64 của ít nhất 32 byte ngẫu nhiên>
AUTH_SERVICE_KEY=<secret riêng, tối thiểu 32 ký tự>
PROJECT_SERVICE_KEY=<secret riêng, tối thiểu 32 ký tự>
DRS_SERVICE_KEY=<secret riêng, tối thiểu 32 ký tự>
GATEWAY_SERVICE_KEY=<secret riêng, tối thiểu 32 ký tự>
BOOTSTRAP_DIRECTOR_USERNAME=<tên đăng nhập khởi tạo>
BOOTSTRAP_DIRECTOR_PASSWORD=<mật khẩu mạnh>
BOOTSTRAP_ADMIN_USERNAME=<tên đăng nhập khởi tạo>
BOOTSTRAP_ADMIN_PASSWORD=<mật khẩu mạnh>
```

### 2. Project Service

```text
PROJECT_PORT=10000
PROJECT_BIND_ADDRESS=0.0.0.0
PROJECT_DB_URL=jdbc:postgresql://HOST:PORT/DATABASE?currentSchema=ptqd_project
PROJECT_DB_USER=DATABASE_USER
PROJECT_DB_PASSWORD=<Render DB password>
SPRING_FLYWAY_SCHEMAS=ptqd_project
SPRING_FLYWAY_DEFAULT_SCHEMA=ptqd_project
SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE=3
AUTH_URL=https://AUTH_SERVICE.onrender.com
AUTH_SERVICE_KEY=<đúng secret AUTH_SERVICE_KEY đã đặt ở Auth>
PROJECT_SERVICE_KEY=<đúng secret PROJECT_SERVICE_KEY đã đặt ở Auth>
DRS_SERVICE_KEY=<đúng secret DRS_SERVICE_KEY đã đặt ở Auth>
```

### 3. Document Report Service

```text
DRS_PORT=10000
DRS_BIND_ADDRESS=0.0.0.0
DRS_DB_URL=jdbc:postgresql://HOST:PORT/DATABASE?currentSchema=ptqd_drs
DRS_DB_USER=DATABASE_USER
DRS_DB_PASSWORD=<Render DB password>
SPRING_FLYWAY_SCHEMAS=ptqd_drs
SPRING_FLYWAY_DEFAULT_SCHEMA=ptqd_drs
SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE=3
DRS_SERVICE_KEY=<đúng secret DRS_SERVICE_KEY đã đặt ở Auth>
AUTH_URL=https://AUTH_SERVICE.onrender.com
PROJECT_URL=https://PROJECT_SERVICE.onrender.com
DRS_FILES=/app/imports
```

### 4. Gateway

```text
GATEWAY_PORT=10000
GATEWAY_BIND_ADDRESS=0.0.0.0
JWT_SECRET=<giống hệt JWT_SECRET của Auth>
AUTH_URL=https://AUTH_SERVICE.onrender.com
PROJECT_URL=https://PROJECT_SERVICE.onrender.com
DRS_URL=https://DRS_SERVICE.onrender.com
```

Tạo secrets độc lập, ngẫu nhiên cho từng `*_SERVICE_KEY`; chỉ chia sẻ cùng một secret cho đúng các service cần xác minh nó như hướng dẫn trên. `JWT_SECRET` phải là Base64 chuẩn của tối thiểu 32 byte ngẫu nhiên, và cùng giá trị ở Auth với Gateway. Không commit secret hoặc `.env`.

## Thứ tự tạo và triển khai

1. Tạo PostgreSQL Free, chọn region, tạo ba schema và chép thông tin DB.
2. Tạo Auth Service, đặt biến môi trường của Auth, deploy và chờ `/actuator/health` healthy. Có thể tạm đặt `PROJECT_URL` theo hostname dự kiến của service Project.
3. Tạo Project Service, đặt URL Auth và các biến DB/secret, deploy đến healthy.
4. Tạo Document Report Service, đặt URL Auth/Project và biến DB/secret, deploy đến healthy.
5. Cập nhật `PROJECT_URL` của Auth bằng hostname Project thật nếu cần; deploy lại Auth nếu có đổi.
6. Tạo Gateway cuối cùng với URL của cả ba service và cùng `JWT_SECRET`; deploy đến healthy.

Mỗi service Render Free chỉ có thể gửi yêu cầu private network, không thể nhận yêu cầu private network. Vì vậy luồng service-to-service ở cấu hình Free dùng URL HTTPS công khai `onrender.com`; không dùng hostname `.internal`. Các endpoint nội bộ vẫn yêu cầu cặp `X-Service-Name`/`X-Service-Key`; Gateway xóa các header danh tính nội bộ do client gửi trước khi chuyển tiếp. Giữ database trên internal URL. Dùng một region thống nhất.

## Kết nối frontend Vercel với Gateway

Frontend hiện gọi API bằng đường dẫn tương đối `/api/v1/...`. Thêm rewrite tại cấu hình Vercel để request cùng origin được chuyển tới Gateway, không cần sửa URL API phía frontend và không phụ thuộc CORS:

```json
{
  "rewrites": [
    { "source": "/api/v1/:path*", "destination": "https://GATEWAY_SERVICE.onrender.com/api/v1/:path*" }
  ]
}
```

Thay hostname bằng URL Gateway sau deploy. Lưu cấu hình rewrite vào `vercel.json` ở root của project Vercel (hoặc cấu hình rewrite tương đương trong pipeline deploy), sau đó redeploy frontend. Frontend Vite hiện dùng `GATEWAY_URL` chỉ làm proxy cho máy chủ phát triển cục bộ; biến này không tự đổi request trong bản build production.

## Giới hạn gói Free

Render Free web services spin down khi idle và cold start có thể mất thời gian. Bốn service và database cùng tính vào giới hạn sử dụng của workspace; 750 free instance hours là dùng chung theo tháng. Free web services không nhận private network traffic. Free PostgreSQL hết hạn sau 30 ngày, dung lượng 1 GB; filesystem service không bền vững và Render có thể restart service. Đây là cấu hình demo/đánh giá, không phù hợp lưu dữ liệu dài hạn. Kiểm tra trang Free của Render trước khi triển khai vì hạn mức có thể thay đổi: https://render.com/docs/free
