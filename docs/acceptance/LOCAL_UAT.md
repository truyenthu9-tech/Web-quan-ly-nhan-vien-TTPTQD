# Hồ sơ nghiệm thu MVP local

Nghiệm thu kỹ thuật dùng dữ liệu giả lập do bộ kiểm thử sinh. Các quyết định áp dụng ghi tại [ASSUMPTIONS.md](../../ASSUMPTIONS.md).

| Vai trò | Luồng cần xác nhận | Bằng chứng kỹ thuật |
| --- | --- | --- |
| Admin | Đăng nhập và cấp/quản lý tài khoản Giám đốc, Nhân viên theo phạm vi. | smoke.mjs và browser.mjs |
| Giám đốc | Xem tiến độ theo nhân viên, xác nhận thành viên, duyệt/từ chối, chuyển giao, xem báo cáo và thông báo. | smoke.mjs và browser.mjs |
| Nhân viên | Tạo/tham gia dự án, gửi lịch, nhập Word/Excel, xác nhận từng phần, cập nhật kết quả đúng bước. | smoke.mjs và browser.mjs |
| Vận hành | Build, health, giới hạn DB, phục hồi thử, tái nhận lease, tải giả lập. | Maven verify, runtime-checks.mjs, restore-db.mjs |

Xác nhận của đại diện nghiệp vụ, dữ liệu Office được phép dùng trong nghiệm thu chính thức, kết quả UAT và quyết định phát hành ghi tại T27. Chưa ghi nhận phê duyệt bàn giao trong hồ sơ này.
