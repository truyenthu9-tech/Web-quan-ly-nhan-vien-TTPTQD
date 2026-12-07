# Tiến độ triển khai MVP

- Kế hoạch 7 phase và 28 task đã được chủ dự án phê duyệt trong chat ngày 28/11/2026. Các quyết định tạm thời và quyền tự quyết kỹ thuật đã được ghi tại [ASSUMPTIONS.md](ASSUMPTIONS.md).
- Lúc bắt đầu triển khai, thư mục dự án chỉ có hồ sơ lập kế hoạch. Tệp tiến độ được tạo trong đợt triển khai này.
- Đã dựng Maven reactor, bốn tiến trình backend, React, API phiên bản và cấu hình PostgreSQL local. Hai tài liệu gốc được dùng làm nguồn chỉ đọc.
- T00–T25 đã có kết quả triển khai và bằng chứng theo từng task trong [TASK_CHECKLIST.md](TASK_CHECKLIST.md). T26 có bằng chứng kỹ thuật local. T27 đã có [hồ sơ UAT](docs/acceptance/LOCAL_UAT.md), chờ nghiệm thu chính thức.

## Kiểm chứng trên Windows local

| Hạng mục | Kết quả |
| --- | --- |
| Backend | Maven `verify` đạt cho Gateway và ba service. 6 kiểm thử Java đạt. Flyway áp dụng migration trên PostgreSQL 18. |
| Frontend | Vite build thành công. 3 kiểm thử API client đạt. Chrome headless kiểm chứng ba vai trò, phiên, báo cáo, bố cục mobile, tạo dự án, gửi lịch và xác nhận lô Excel trên giao diện. |
| Tích hợp | 9 kịch bản qua Gateway đạt, gồm tạo dự án idempotent đồng thời, xác nhận thành viên, từ chối/duyệt lịch, Word/Excel, xác nhận nhiều đợt, chống trùng, thống kê, cảnh báo, chuyển giao và chặn vô hiệu hóa sớm. Ca snapshot đối chiếu số liệu trước và sau khi cập nhật kết quả. |
| Tác vụ nền | Tác vụ có lease hết hạn được nhận lại. Tác vụ hết số lần thử chuyển FAILED. |
| Tải mẫu | 80 yêu cầu đọc qua Gateway, 8 đồng thời, p95 22,6 ms và 372,7 yêu cầu/giây trên dữ liệu giả lập local. Đây là số đo tham chiếu cho máy này. |
| Phục hồi | Cả 3 role kết nối được database của mình và bị từ chối ở 2 database còn lại. Khôi phục và đối chiếu 27 bảng, 9 tệp nhập và cấu hình/khóa bằng SHA-256. Thời gian diễn tập sao chép và kiểm tra 2.021 ms. |
| Nguồn yêu cầu | SHA-256 của cả hai tài liệu Downloads khớp trước và sau triển khai. |

## Làm lại giao diện React

- Áp dụng hệ thống thiết kế tương phản cao từ `ui-ux-pro-max`. Giao diện mới bao phủ đăng nhập, điều hướng theo vai trò, theo dõi nhân viên, quản lý tài khoản, dự án, 12 bước, lịch, nhập Office, thống kê, thông báo và báo cáo.
- Số liệu tổng quan và thao tác nghiệp vụ dùng các endpoint hiện có qua Gateway. Kiểm tra bằng Chrome với cả ba vai trò, điều hướng bàn phím và lịch sử trình duyệt, viewport 375, 768, 812, 1024 và 1440 px. Kiểm thử đầu cuối đi từ cấp tài khoản đến tạo dự án, duyệt lịch, chỉnh và xác nhận lô Excel rồi ghi kết quả.
- Build Vite, 3 ca API client và 9 kịch bản hồi quy qua Gateway đều đạt. Bảng chuyển sang bố cục dọc trên điện thoại. Các cặp màu chữ chính, điều hướng và trạng thái được đo từ 6,05:1 trở lên.

## Chạy backend và dữ liệu bằng Docker

- Cụm Compose `ptqd-land` chạy Gateway, Auth, Project, DRS và PostgreSQL 18. React chạy trên Windows tại cổng 5173, gọi Gateway Docker qua cổng 8080.
- Đã sao lưu và khôi phục ba database local sang Docker. Đối chiếu 22 tài khoản, 9 dự án và 16 lô nhập. Đã đối chiếu SHA-256 của 16 tệp nhập. Bản sao nằm trong `work/docker/backup`.
- Đã xác minh đăng nhập, đọc danh sách nhân viên, thống kê dự án và báo cáo qua proxy của React. Cả năm container đạt health check.

## Mục còn mở

- T26 còn xác minh TLS khi chạy qua mạng, thử tải trên dữ liệu đại diện, diễn tập phục hồi cả cụm ứng dụng và đối chiếu RPO/RTO với mục tiêu đã được duyệt.
- T27 cần đại diện nghiệp vụ chạy UAT và quyết định bàn giao. Chạy local tại `http://127.0.0.1:5173`. Hướng dẫn khởi động và vị trí thông tin đăng nhập trong [README.md](README.md).

## Quản lý người dân thủ công ngày 29/11/2026
- API danh sách, thêm có khóa idempotency, sửa và xóa có version/phân quyền người phụ trách. Migration V4 bổ sung hồ sơ riêng theo dự án; màn hình 12 bước và chuyển giao đọc cùng thông tin hiệu lực. Xóa giữ lịch sử phân công và kết quả.
- Giao diện thêm tìm kiếm, form nhập họ tên/mã/địa chỉ và xác nhận xóa. Không chạy bộ kiểm thử theo yêu cầu người dùng. Chưa nghiệm thu thao tác trên trình duyệt.

## Kênh Zalo ngày 08/12/2026

- Đã triển khai outbox bền vững trong DRS, bổ sung tên nhân viên qua Auth nội bộ và hạn bước từ Project. Giữ token/Chat ID ngoài repository. PC tắt gửi thật, chỉ Redmi bật.
- Webhook qua Cloudflare hiện tại đã qua setWebhook, getWebhookInfo và testWebhook. Chủ dự án xác nhận nhận tin thử và tin tự động. Ngrok thử kích hoạt đã được hoàn nguyên, website tiếp tục qua Cloudflare.
- Ca giả lập bước 4, 12/20 hồ sơ đạt 60%: UI public hiển thị, ba chu kỳ scheduler có đúng một delivery SENT với một lượt gửi. Dữ liệu giả đã dọn theo UUID và mã riêng.
- Theo yêu cầu sau kiểm thử, Zalo gom cảnh báo mới/chưa gửi vào 12:00 Asia/Ho_Chi_Minh từ 08/12/2026. Các cảnh báo sau 12h xếp trưa hôm sau. UNKNOWN được giữ để đối soát, không tự gửi lại.
- Hai Bot ID do trang quản lý và getMe cung cấp vẫn khác nhau. Cả SDK và hai hostname API trả cùng account_name; webhook và tin gửi đã được xác minh thực tế. Chưa có căn cứ chính thức giải thích quan hệ hai ID.
