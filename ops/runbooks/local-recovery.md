# Phục hồi và xác minh MVP local

## Trạng thái chạy

- Thực hiện trên dữ liệu kiểm thử. Các giá trị kết nối và tài khoản khởi tạo nằm trong `work/local/settings.json` được sinh riêng trên máy.
- Dùng `ops/local/Start.ps1` và `ops/local/Stop.ps1` để quản lý cụm local. Kiểm tra trạng thái từng tiến trình bằng `/actuator/health`, rồi chạy `node tests/integration/smoke.mjs` từ thư mục gốc dự án. Mỗi lần chạy tạo một bộ dự án, tài khoản và hồ sơ giả lập có mã riêng.
- Nếu cần xác định một yêu cầu lỗi, dùng `requestId` từ thông báo của bộ kiểm thử để tra log thành phần trong `work/local`. Chỉ ghi lại kết quả và mã lỗi. Giữ dữ liệu khôi phục, tệp gốc và thông tin đăng nhập ở vùng có quyền giới hạn.

## Sao lưu nhất quán và diễn tập khôi phục

Sau khi `smoke.mjs` đã tạo các tệp nhập, chạy `node tests/integration/restore-db.mjs` từ thư mục gốc. Script kiểm tra quyền kết nối chéo, khôi phục theo snapshot của từng DB, rồi đối chiếu SHA-256 của tệp nhập và bản sao cấu hình chứa khóa. Script dọn các DB và bản sao tạm do nó tạo. Thời gian in ra là thời gian diễn tập local. Để kiểm thử khởi động ứng dụng từ bản khôi phục và đo thời gian phục hồi đầu cuối, thực hiện các bước dưới đây.

1. Dừng tác vụ ghi và các tiến trình ứng dụng trong lần diễn tập. Giữ PostgreSQL hoạt động để chạy sao lưu. Ghi giờ UTC lúc chốt nguồn và phiên bản các tệp migration. Ghi số tài khoản, dự án, hồ sơ, thửa, receipt, tệp và báo cáo.
2. Kết nối bằng thông tin local đã cấp rồi tạo ba bản `pg_dump -Fc` cho `ptqd_auth`, `ptqd_project` và `ptqd_drs`. Kiểm tra mã thoát của cả ba lần. Sao lưu kho tệp nhập và cấu hình cần thiết cùng lần chốt. Chạy `Get-FileHash` cho tệp nguồn và bản sao, giữ kết quả trong hồ sơ diễn tập.
3. Tạo PostgreSQL đích trống trên cổng loopback riêng. Cấp tài khoản và quyền kết nối riêng cho ba DB theo `ops/local/Initialize.ps1`. Dùng `pg_restore --exit-on-error --no-owner --no-privileges` với đúng tài khoản sở hữu cho từng DB. Chép tệp vào kho tệp riêng và chỉnh endpoint, thông tin kết nối, khóa và đường dẫn cho tiến trình chạy thử theo môi trường đích.
4. Đối chiếu số dòng và mẫu khóa liên kết của ba DB, hash kho tệp, trạng thái lô xác nhận, receipt, lịch và lịch sử kết quả. Khởi động cụm thử với cấu hình đích. Xác minh đăng nhập được bằng tài khoản thử, một lô nháp và báo cáo cũ đọc được, và một chạy lại dùng cùng khóa trả kết quả cũ.
5. Đo thời gian từ khi bắt đầu khôi phục đến khi smoke đạt. Dùng mốc dữ liệu cuối cùng có thể khôi phục để tính độ trễ phục hồi dữ liệu. Ghi giá trị đo, lỗi, lý do và người xác nhận trong hồ sơ T26. Chỉ làm sạch dữ liệu thử sau khi đã lưu bằng chứng và xác định đúng cụm DB đích.

## Tác vụ báo cáo và xác nhận nhập

- Đối chiếu `job` và `import_batch` ở DRS để tìm lô đang xử lý hoặc một kỳ chưa hoàn tất. Với cùng lô, đọc `import_receipt` ở Project để phân biệt đã commit với chưa commit. Giữ nguyên khóa tác vụ và revision khi phục hồi xử lý tự động.
- Sau khi worker khởi động lại, một lease hết hạn sẽ được claim lại theo cơ chế scheduler. Đối chiếu số receipt, lần xác nhận, số báo cáo và thông báo cùng khóa. Tác vụ hết lượt thử cần được điều tra theo lỗi lưu trong job trước khi can thiệp vào hàng đợi.
