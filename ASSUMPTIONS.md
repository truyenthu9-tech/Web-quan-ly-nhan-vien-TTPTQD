# Quyết định tạm thời cho MVP local

**28/11/2026.** Các quyết định dưới đây áp dụng cho vòng phát triển local theo phê duyệt và ủy quyền trong chat. Nghiệm thu chính thức cần xác nhận riêng với Trung tâm.

| Mã | Quyết định áp dụng |
| --- | --- |
| Q01 | Hiển thị Bước 01 đến Bước 12. |
| Q02 | Mã dự án duy nhất. Nhân viên tạo dự án đầu tiên và các nhân viên khác tìm, tham gia theo mã sau họp offline. Giám đốc có thể ghi nhận xác nhận thành viên. Việc xác nhận là ghi nhận kiểm tra của Giám đốc, không phải bước duyệt bắt buộc trước khi thành viên nhập hồ sơ. |
| Q03–Q04 | Một lịch chung. Người tạo lưu và gửi bản nháp đủ 12 mốc. Giám đốc duyệt hoặc từ chối có lý do. Lịch đã duyệt khóa, thay đổi qua phiên bản mới và chỉ có hiệu lực sau duyệt. Dùng thời điểm ISO 8601 có offset. Mốc kết thúc được tính vào thời hạn theo mặc định. |
| Q05 | Dùng mã nội bộ của Trung tâm để nhận diện người. Họ tên/địa chỉ trong hồ sơ giúp phát hiện xung đột, họ tên không là khóa. Khóa thửa dùng địa bàn, số tờ bản đồ và số thửa. Diện tích m² dạng số thập phân, thiếu diện tích hiển thị chưa đủ. |
| Q06–Q08 | Tiến độ bước là số người GREEN chia số người thuộc phạm vi. Mẫu số bằng 0 trả chưa xác định. Tiến độ toàn dự án mặc định là trung bình 12 bước. Tiến độ cá nhân dùng tập người phụ trách. Tỷ lệ tổng hợp nhân viên dùng trọng số số người × 12 trên dự án có dữ liệu. Mỗi người đạt đủ 12 bước tính một lần trong từng dự án. Xếp hạng giữ đồng hạng. Bộ lọc thống kê giới hạn kỳ tham gia. |
| Q09 | Đủ 100% màu xanh. Quá hạn dưới 50% màu đỏ. Các trường hợp còn lại màu xám. Phát cảnh báo nếu dưới chỉ tiêu cấu hình (mặc định 100%) sau khi hết hạn, theo từng nhân viên có dữ liệu. |
| Q10–Q11 | Chốt 17:00 thứ Năm, Asia/Ho_Chi_Minh. Kỳ mặc định là 7 ngày kết thúc lúc cutoff. Snapshot lấy lịch hiệu lực, phân công và kết quả tại cutoff. Dự án vào báo cáo khi ít nhất một mốc lịch giao với kỳ. Gửi và xem lịch sử qua thông báo nội bộ, theo người nhận. |
| Q12 | Admin quản lý Giám đốc và Nhân viên. Giám đốc quản lý Nhân viên và cập nhật hồ sơ cá nhân theo phạm vi. Mật khẩu chỉ được đặt lại và lưu dạng băm. Vô hiệu hóa bảo toàn dữ liệu. |
| Q13 | Trích xuất bằng Apache POI từ DOCX/XLSX. Giữ dữ liệu gốc và vị trí nguồn, người dùng soát và xác nhận. Chưa kích hoạt AI/OCR. Bộ đọc tài liệu có giao diện để thay thế hoặc mở rộng. |
| Q14 | Phần việc chưa có kết quả GREEN ở đủ 12 bước phải được chuyển cho thành viên đang hoạt động trong cùng dự án trước khi vô hiệu hóa. Giám đốc thực hiện chuyển giao, các kết quả đã nhập gắn với hồ sơ và được giữ lại. |
| D05 | Lô có thể xác nhận nhiều đợt. Mỗi đợt khóa revision và các dòng được chọn, lưu biên nhận cùng giao dịch. Dòng còn lại giữ trong lô, dòng đã xác nhận ở chế độ chỉ đọc. |
| D10 | JDK 21, Maven 3.9, Spring Boot 3.5.8, Spring Cloud 2025.0.0, PostgreSQL 18 local và React/Vite. Một instance, ba database và ba role riêng. Local chỉ bind loopback. Thông tin xác thực local phát sinh trong thư mục làm việc khi chuẩn bị môi trường. |
| D11 | Theo yêu cầu nâng cấp của người dùng ngày 29/11/2026, dùng Java 25 LTS thay JDK 21 trong D10. Phạm vi chỉ gồm target biên dịch/runtime backend, image container Java, launcher local và hướng dẫn chạy; không đổi framework, database, React hay hợp đồng. Tác động: Maven reactor bốn module, Dockerfile, ops/local/Start.ps1 và hướng dẫn local. |

Các khóa cấu hình chính gồm `PROJECT_PROGRESS_FORMULA`, `PROJECT_ALERT_TARGET`, `PROJECT_END_BOUNDARY`, `DRS_REPORT_CUTOFF`, `DRS_REPORT_ZONE`, `DRS_REPORT_PERIOD_DAYS`. Chu kỳ quét, giới hạn tệp và thông số phiên nằm trong cấu hình của service tương ứng. Chính sách lưu trữ sản xuất, RPO/RTO và mục tiêu tải cần chốt trong nghiệm thu vận hành.

- 29/11/2026: Theo yêu cầu chủ dự án, thêm danh sách toàn bộ người dân ngay tại trang 12 bước. Nhân viên thêm/sửa/xóa khỏi danh sách các hồ sơ mình phụ trách. Họ tên bắt buộc, mã và địa chỉ tùy chọn. Thông tin sửa tay có phạm vi dự án. Xóa kết thúc phân công hiện hành, giữ lịch sử; tiến độ hiện tại tính lại theo tập đang theo dõi.
- 06/12/2026, A3 (Q06–Q09): Chủ dự án chốt loại hộ khỏi mẫu số từ bước ghi RED. Ví dụ bước 4 có 10 hộ, 6 GREEN, 2 RED và 2 chưa xử lý thì tiến độ là 75% (6/8). Hai hộ RED tiếp tục bị loại ở bước 5 và các bước sau. Nếu đã có phân công nhưng không còn hộ đủ điều kiện, hiển thị 100% và không phát cảnh báo thiếu tiến độ. Phạm vi chưa từng có hộ nào được phân công tại thời điểm tính vẫn hiển thị chưa xác định. Quy tắc áp dụng cho tiến độ hiện tại và snapshot mới. Snapshot tuần đã lưu giữ nguyên nội dung. Tiêu chí hộ hoàn tất đủ 12 bước và điều kiện vô hiệu hóa nhân viên tiếp tục áp dụng theo Q08, Q14.

- 08/12/2026, Q11/D09 Zalo: Chủ dự án phê duyệt thêm kênh Zalo cho Giám đốc, triển khai PC và Redmi. Chỉ Redmi được bật gửi thật sau khi xác minh Chat ID. Dùng outbox bền vững, retry lỗi kết nối, giữ UNKNOWN khi mất phản hồi để đối soát trước khi gửi lại. Không gửi dữ liệu cá nhân hộ dân.

- 08/12/2026, Q11/D09 giờ gửi Zalo: Chủ dự án chốt chỉ gửi cảnh báo quá hạn mới, chưa từng gửi, gom vào 12:00 hằng ngày theo Asia/Ho_Chi_Minh, tính cảnh báo phát sinh từ 08/12/2026. Cảnh báo sau 12h vào trưa hôm sau, không nhắc lại cảnh báo đã gửi. Thay quyết định tạm bắt đầu từ ngày mai. Chỉ Redmi bật kênh, PC giữ mặc định tắt. Ánh xạ tài khoản giamdoc với Zalo Nguyễn Văn Truyện đã xác minh qua webhook.
