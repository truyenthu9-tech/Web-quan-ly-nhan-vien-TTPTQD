# Cảnh báo Zalo trong DRS

DRS tạo `zalo_delivery` trong cùng giao dịch `Jobs.finish` với thông báo OVERDUE mới. Sender xử lý một bản ghi mỗi 10 giây, kết nối tối đa 3 giây và chờ phản hồi tối đa 8 giây. API nghiệp vụ không gọi Zalo. PC mặc định tắt.

## Cấu hình máy gửi

- `DRS_ZALO_ENABLED=true` chỉ trên Redmi.
- `DRS_ZALO_TOKEN_FILE` trỏ tới tệp token UTF-8 riêng tư ngoài repository, quyền 0600.
- `DRS_ZALO_RECIPIENTS_FILE` trỏ tới JSON riêng tư, quyền 0600. Mỗi khóa là UUID tài khoản Giám đốc Auth, giá trị có `chatId` và `verified: true`. Chỉ tạo ánh xạ sau khi đối chiếu người nhận.
- `DRS_ZALO_SEND_DELAY_MS` mặc định 10000.
- `DRS_ZALO_SEND_TIME=12:00` và `DRS_ZALO_SEND_ZONE=Asia/Ho_Chi_Minh` gom cảnh báo mới vào lần 12h tiếp theo. Cảnh báo phát sinh sau 12h được xếp cho trưa hôm sau. Retry lỗi mạng có thể gửi muộn hơn giờ dự kiến.
- `DRS_ZALO_START_DATE=2026-12-08` trên Redmi đối soát các cảnh báo phát sinh từ ngày được chủ dự án chọn nhưng chưa có hàng đợi. Không đưa thông báo trước ngày này vào kênh Zalo.

Sender kiểm tra người nhận còn là Giám đốc hoạt động trước mỗi lần gửi. Chỉ cảnh báo mới, chưa từng gửi cho tài khoản được ánh xạ được xếp hàng. Không nhắc lại cảnh báo đã gửi vào ngày sau. Nội dung dùng tên nhân viên, tên dự án, bước, hạn và số đếm tổng hợp. Không truyền hồ sơ người dân. Các cảnh báo cũ thiếu tên nhân viên hoặc hạn được bổ sung qua API nội bộ có xác thực trước khi gửi, không đọc chéo database.

## Retry và kết quả chưa xác định

Khóa `(notification_id,recipient_id)` chống trùng hàng đợi. Claim dùng `FOR UPDATE SKIP LOCKED`, ghi SENDING trước HTTP. SENT cần `ok=true` và `message_id`. Lỗi kết nối trước khi gửi hoặc HTTP 429 được retry với giãn nhịp tăng dần, tối đa một giờ. Trạng thái tồn tại qua lần khởi động lại. Lỗi token/quyền bị từ chối là FAILED.

Timeout, HTTP 5xx, phản hồi không xác nhận hoặc sender dừng trong lúc gửi chuyển UNKNOWN và không tự gửi lại. Người vận hành phải đối chiếu hội thoại trước khi xác nhận đã gửi hoặc cho phép retry. API sendMessage hiện chưa công bố idempotency key, nên không thể cam kết tuyệt đối gửi đúng một lần khi mất phản hồi. UNKNOWN/FAILED được giữ để xử lý. Không log URL chứa token hoặc exception HTTP thô.

Scheduler quét bù tối đa 120 mốc phút mỗi lượt từ job OVERDUE cuối lưu trong DB. Job OVERDUE lỗi mạng tiếp tục retry sau khi hết nhóm lượt thử. Job nhập Office giữ chính sách hiện có.

## Triển khai

Sao lưu ba database và cấu hình/build. Thay JAR Auth, Project, DRS và web đã build, kiểm health sau từng lần restart. Gateway, PostgreSQL và Nginx tiếp tục chạy. Nếu health thất bại, khôi phục JAR/config/web đã sao lưu và restart các service đổi. Migration V2 chỉ thêm bảng. Giữ bảng outbox và biên nhận khi rollback ứng dụng, không khôi phục database đè lên các ghi mới.

## Kiểm thử

`ZaloBotTest` gọi HTTP server loopback bằng token giả. `ZaloDeliveryTest` và `ReportsRecoveryTest` dùng `PTQD_ZALO_TEST_DB`, bắt buộc trỏ tới PostgreSQL kiểm thử riêng. `tests/integration/zalo-overdue.mjs` dùng ba backend cô lập tại 18081–18083 và cấu hình giả trong `work/zalo-test`.

## Webhook

`/integrations/zalo/webhook` xác thực header `X-Bot-Api-Secret-Token` bằng tệp `DRS_ZALO_WEBHOOK_SECRET_FILE`. Chỉ lưu tin nhắn riêng tư có tên và mã xác nhận khớp `DRS_ZALO_VERIFY_NAME`, `DRS_ZALO_VERIFY_MARKER` vào `DRS_ZALO_VERIFIED_EVENT_FILE`. Không ghi body sự kiện vào log. Trên Redmi, Nginx chỉ proxy thêm đúng đường dẫn này tới DRS qua loopback, Cloudflare Tunnel hiện tại cung cấp HTTPS. Secret và các tệp người nhận có quyền 0600. Website và endpoint nghiệp vụ dùng tuyến hiện có.
