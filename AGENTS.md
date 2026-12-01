# Hướng dẫn làm việc trong dự án

## Trạng thái và căn cứ

- Chủ dự án đã phê duyệt kế hoạch và ủy quyền các quyết định tạm thời cho MVP local. Đọc `ASSUMPTIONS.md` để kiểm tra quyết định đang áp dụng và `IMPLEMENTATION_PROGRESS.md` để tiếp tục đúng task.
- Bắt đầu task triển khai khi đã có phê duyệt và đủ tiền nhiệm, điều kiện Q/D. Đọc `IMPLEMENTATION_PLAN.md`, `DEPENDENCY_MAP.md` và `TASK_CHECKLIST.md` trước khi nhận task. Xem `PROJECT_STRUCTURE.md` và `IMPLEMENTATION_RISKS.md` khi thay đổi mã hoặc hợp đồng.
- Hai tài liệu phân tích/thiết kế v0.1 ở Downloads là nguồn tham chiếu chỉ đọc. Q01–Q14 là các vấn đề cần xác nhận. Ghi quyết định, người phê duyệt, phạm vi và tác động tới task trước khi sử dụng. Ghi và xin phân giải nếu các tài liệu mâu thuẫn.
- Bảo toàn hai tài liệu gốc trong Downloads.

## Phạm vi và kiến trúc

- Phạm vi sản phẩm là nội bộ Trung tâm, theo dõi vận động 12 bước và phần việc đã phân công offline. Giữ nguyên các giới hạn của PT đối với thủ tục pháp lý, cổng người dân và giao việc online.
- Dùng React, Spring Boot, Spring Security, Spring Cloud Gateway, PostgreSQL, Apache POI và REST theo TK. Duy trì Auth, Project, DRS và Gateway theo trách nhiệm đã nêu. Ghi các lựa chọn tạm thời được ủy quyền trong `ASSUMPTIONS.md`. Đối chiếu với chủ dự án trước khi dùng chúng làm quy tắc chính thức.
- Mỗi service quản lý migration và dữ liệu của mình. Chỉ đọc/ghi chéo qua API nội bộ có xác thực theo hợp đồng. Mọi quyền đối tượng kiểm ở server, mặc định từ chối. Giao diện Giám đốc chỉ đọc kết quả trong phạm vi.
- Giữ ràng buộc một trách nhiệm hiện hành cho cặp dự án–người dân. Khóa lịch theo phạm vi và phiên bản. Ghi kết quả theo đúng dự án–người dân–bước, kèm lịch sử trong giao dịch. Giữ quy tắc bước tương lai và quá hạn theo BR07 và các mốc đã xác nhận.
- Giữ nguồn nhập và bản nháp, xác nhận trước commit. POI chạy trước. Chỉ bật AI và cung cấp dữ liệu khi được duyệt theo Q13. Không dùng dữ liệu cá nhân thật, tệp gốc, token hoặc mật khẩu trong commit, log hay fixture. Dùng dữ liệu giả lập hoặc bộ mẫu đã được phép theo phạm vi được duyệt.
- Giữ tính nhất quán khi retry, lỗi một phần và đồng thời. Receipt, job key, khóa sự kiện và snapshot làm theo hợp đồng đã xác nhận. Chỉ công bố chỉ số, chỉ tiêu, kênh và kỳ báo cáo đã được duyệt.

## Khi đóng task

1. Kiểm tra đúng phạm vi, quyền, hợp đồng và các task phụ thuộc.
2. Chạy kiểm tra phù hợp với tiêu chí trong kế hoạch. Ghi bằng chứng kiểm thử ca chính và ca âm, gồm dữ liệu thiếu, trạng thái sai, lỗi phụ thuộc, version cũ hoặc thao tác đồng thời khi áp dụng.
3. Cập nhật checklist với người phụ trách, bằng chứng và kết quả review. Ghi blocker có mã Q/D, task chịu ảnh hưởng và điều kiện tiếp tục.
4. Chỉ bàn giao sau mốc T27 và quyết định của chủ dự án.
