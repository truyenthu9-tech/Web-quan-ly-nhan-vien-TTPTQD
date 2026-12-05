# Báo cáo tiếp quản tích hợp nghiệp vụ Nhân viên TTPTQD

Ngày 05/12/2026. Trạng thái bàn giao mã nguồn là **COMPLETED_STATIC** cho các mục mô tả dưới đây. Trạng thái vận hành là **NOT_TESTED**.

## 1. Trạng thái khi tiếp quản

- TARGET nằm tại `C:\Users\Admin\Downloads\Web-quan-ly-nhan-vien-TTPTQD-main`.
- SOURCE nằm tại `C:\Users\Admin\Downloads\aaaa-2\aaaa-2` và được dùng để đối chiếu chỉ đọc.
- TARGET đang ở nhánh `feat/employee-workflow-integration` tại `f88aa95` (Show workflow step names in director view).
- Git ghi nhận 20 tệp theo dõi đã sửa với 3.586 dòng thêm và 331 dòng xóa, 5 tệp mới chưa theo dõi và vùng staged trống. Các số này lấy từ thư mục thực tế.
- Không tìm thấy checklist bàn giao riêng của Carbon trong TARGET. Căn cứ bàn giao là Git diff, mã nguồn, hợp đồng và các tài liệu dự án hiện có. `TASK_CHECKLIST.md` vẫn ghi T27 chờ nghiệm thu. Các số liệu kiểm thử được chuyển giao chưa được xác nhận trong phiên này.

## 2. Phần Carbon đã tích hợp đúng về mặt mã nguồn

- **COMPLETED_STATIC** Gateway tách các tuyến nhập sang DRS. Trình hướng dẫn và bộ đọc hỗ trợ XLSX, XLS, DOCX và CSV, nhận tiêu đề nhiều tầng, phân tích theo sheet, ánh xạ cột, lưu mẫu ánh xạ trong trình duyệt, chuyển TCVN3 và trả dữ liệu xem trước.
- **COMPLETED_STATIC** Luồng nhập giữ tệp nguồn, bản nháp và vị trí ô, lưu tùy chọn trong job trích xuất. API lô tiếp tục kiểm tra chủ lô và tư cách thành viên. Luồng xác nhận sử dụng revision, Idempotency-Key và kiểm tra nghiệp vụ ở Project Service.
- **COMPLETED_STATIC** Carbon đã đặt Gemini ở DRS, tắt mặc định ở máy chủ, đọc khóa qua môi trường và bổ sung lựa chọn theo từng lần nhập. Bộ đọc tiêu chuẩn là luồng dự phòng.
- **COMPLETED_STATIC** Nhân viên có trang từng bước, nút điều hướng, truy cập chi tiết thửa và lịch sử. Carbon đã tách nhánh truy vấn danh sách bước của Giám đốc.
- **COMPLETED_STATIC** Wizard dùng lại các thành phần React và token Frost/Smoke của TARGET. Hai bộ kiểm thử Java do Carbon bổ sung được giữ nguyên.

## 3. Vấn đề phát hiện trong phần tích hợp

- PATCH bản nháp nhận cả cờ cảnh báo do trình duyệt gửi. Thao tác lưu hoặc hợp nhất có thể xóa cảnh báo sai ký tự và không đọc được dù người dùng chưa xác nhận đối chiếu. Dòng có gợi ý Gemini chưa có trạng thái rà soát bắt buộc.
- API kiểm tra có thể trả cùng một dòng trong danh sách hợp lệ và danh sách có lỗi. Khóa tải lên chỉ so sánh hash tệp, nên yêu cầu lặp lại với cấu hình trích xuất khác có thể nhận về kết quả của lô cũ.
- Có thể gửi bản nháp khi xem trước còn cập nhật. Mỗi thao tác chỉnh cấu hình có thể gửi lại tệp ngay. Hộp sửa dòng dùng một trường gộp số thửa/tờ bản đồ và thiếu ô sửa hai diện tích bổ sung.
- Nhóm hợp nhất ở giao diện có thể dựa vào tên đơn lẻ. API chưa kiểm tra đủ rằng các dòng cùng hộ, cùng thửa và có giá trị tương thích.
- Kết quả cũ của bước đang xem có thể che trạng thái và lý do từ chối ở bước trước. Nút quay lại có thể trỏ về bước vừa mở khi đã chuyển giữa nhiều bước. Thêm hoặc xóa cục bộ trên trang đang lọc có thể làm lệch thứ tự và tổng trang.
- Lỗi đánh dấu thông báo có thể bị nuốt nhưng giao diện vẫn đổi trạng thái. CSS cho nút thao tác được đổi ở selector dùng chung, có thể tác động đến Giám đốc.

## 4. Phần đã sửa khi tiếp quản

- DRS lấy metadata cảnh báo từ bản nháp trong DB dưới khóa lô và chỉ nhận trường dữ liệu có thể chỉnh sửa. Xác nhận rà soát nguồn truyền bằng `sourceReviewed`. Cảnh báo định dạng thiếu, diện tích âm, không đọc được và lệch ký tự đi qua quy tắc kiểm tra ở máy chủ. Gợi ý trích xuất hoặc ánh xạ từ AI phải được nhân viên rà soát trước khi xác nhận. Sửa lại dữ liệu sau rà soát yêu cầu xác nhận lại.
- Chuẩn hóa xử lý cấu hình JSON rỗng hoặc không hợp lệ. Cùng khóa tải lên phải khớp nội dung tệp và cấu hình để tái sử dụng lô. Dòng bị DRS chặn được loại khỏi `validRows`. Hợp nhất kiểm tra cùng người, thửa, tờ và địa bàn, từ chối xung đột trường và xử lý riêng mã hồ sơ sinh tự động.
- Wizard trì hoãn yêu cầu xem trước 300 ms khi đổi cấu hình, bỏ phản hồi cũ và chặn gửi khi preview còn cập nhật hoặc chưa có sheet được chọn. Nếu xem trước lỗi, người dùng có thể thử lại hoặc dùng luồng tải chuẩn. Thông báo opt-in mô tả rõ loại dữ liệu có thể gửi Gemini. Sheet người dùng bỏ chọn được bỏ qua trước khi trích xuất và tắt AI trong lần xem trước sheet đó.
- Hộp rà soát cho phép sửa riêng số thửa, tờ bản đồ và các diện tích. Số đã trích xuất được giữ nguyên nếu người dùng không sửa. Dự án đích hiển thị theo lô vì API xác nhận luôn ghi vào dự án đó. Họ tên là trường tối thiểu theo luồng xác nhận hiện hành. Cảnh báo thiếu được bộ đọc gắn vẫn yêu cầu xử lý. Danh sách hiển thị lỗi nếu tải số liệu tổng hợp thất bại.
- Kết quả từ chối ở bước trước được ưu tiên trong dữ liệu Nhân viên, gồm thống nhất trạng thái lọc và ghi chú. Quyền ghi và khóa khi đã có từ chối ở bước trước tiếp tục được kiểm ở server. Lịch sử yêu cầu vai trò Nhân viên và phân công đang hiệu lực. Giám đốc tiếp tục truy cập thửa đất theo bước và theo nhân viên.
- Chuyển giữa các trang con dùng lại vị trí trong lịch sử điều hướng. Danh sách nạp lại trang hiện tại khi thay đổi ảnh hưởng đến bộ lọc hoặc thứ tự, về trang hợp lệ cuối khi xóa hết kết quả ở trang hiện tại. Đánh dấu thông báo đổi giao diện sau khi máy chủ thành công. Kiểu xuống dòng của nhóm nút được giới hạn ở giao diện Nhân viên.

## 5. Danh sách chức năng Nhân viên

| Hạng mục | Trạng thái | Phạm vi |
| --- | --- | --- |
| Wizard và bộ đọc | COMPLETED_STATIC | XLSX/XLS/DOCX/CSV, chọn sheet, dòng tiêu đề, tiêu đề nhiều tầng, ánh xạ, mẫu ánh xạ, chuyển TCVN3 |
| Rà soát và xác nhận | COMPLETED_STATIC | Xem dữ liệu và vị trí nguồn, cảnh báo theo dòng và chi tiết trường, sửa bản nháp, chặn lỗi và xác nhận một phần |
| Gemini tùy chọn | COMPLETED_STATIC | Cờ máy chủ, khóa môi trường, opt-in theo lần nhập, bộ đọc dự phòng, rà soát trước khi xác nhận |
| Quy trình 12 bước | COMPLETED_STATIC | Trang từng bước, đi tới hồ sơ, lọc, xem thửa và lịch sử, hiển thị lý do và khóa sau từ chối |
| Danh sách và phản hồi | COMPLETED_STATIC | Giữ bộ lọc và trang khi cập nhật, sửa trạng thái tại chỗ khi phù hợp, thông báo đang tải/rỗng/lỗi/thành công |
| Nghiệm thu chức năng và vận hành | NOT_TESTED | Cần chạy riêng theo phần 13 |

## 6. Tệp thêm mới và chỉnh sửa

Mốc so sánh là HEAD `f88aa95`. Tên Java bên dưới được ghi theo module/package để tránh lặp đường dẫn.

| Nhóm | Tệp |
| --- | --- |
| Hợp đồng | `contracts/public/citizens.json`, `contracts/public/drs.json`, `contracts/public/project.json` |
| Gateway | `gateway/src/main/java/vn/ptqd/gateway/Routes.java` |
| DRS, package `vn.ptqd.drs` | `DocumentExtractor.java`, `ErrorAdvice.java`, `ImportController.java`, `Imports.java`, `Jobs.java`, `OfficeReader.java`, `Worker.java`, `src/main/resources/application.properties` |
| Project Service, package `vn.ptqd.project` | `Citizens.java`, `Progress.java` |
| React/CSS, dưới `web/src` | `app/app.css`, `components/ui.jsx`, `features/citizens.jsx`, `features/imports.jsx`, `features/projects.jsx`, `features/reporting.jsx` |
| Test được Carbon sửa từ trước | `services/document-report-service/src/test/java/vn/ptqd/drs/OfficeReaderTest.java` |
| Tệp mới có sẵn khi tiếp quản, package DRS | `GeminiFieldParser.java`, `ImportInspection.java`, `ImportOptions.java`, `Tcvn3Converter.java`, và test `GeminiFieldParserTest.java` |
| Tệp mới trong phiên này | `EMPLOYEE_INTEGRATION_REPORT.md` |

Trong 21 tệp sửa so với HEAD, phiên này trực tiếp chỉnh `contracts/public/{citizens,drs,project}.json`, `ImportController.java`, `Imports.java`, `OfficeReader.java`, `Progress.java` và sáu tệp React/CSS ở trên. Phiên này cũng chỉnh `ImportOptions.java`, tệp mới của Carbon.

## 7. API, DTO, dependency và migration

- **DRS** `POST /api/v1/projects/{p}/imports/inspect` nhận multipart `file` và `options` tùy chọn, trả `ImportInspection` gồm cờ AI, danh sách sheet, cột, ánh xạ, thống kê, mẫu dòng và cảnh báo. `POST /api/v1/projects/{p}/imports` tiếp tục nhận Idempotency-Key và trả 202.
- **DRS** `PATCH /api/v1/imports/{id}/rows/{row}` nhận `draftData`, `revision`, và `sourceReviewed` tùy chọn. `/validate`, `/confirm` và `/merge` tiếp tục kiểm soát revision và dòng thuộc lô. Lỗi như `AI_REVIEW_REQUIRED` được trả theo từng dòng. Xác nhận vẫn gọi Project Service để kiểm tra và commit theo hợp đồng nội bộ hiện hành.
- **Project Service** `GET /api/v1/projects/{p}/steps/{n}/citizens` trả thêm `rejectedStep` cho Nhân viên. `GET /api/v1/projects/{p}/citizens/{pc}/history` đọc `result_history` theo phân công. `GET .../parcels` cho Nhân viên bỏ `stepNo` khi mở từ danh sách hồ sơ. Carbon bổ sung `version` vào phản hồi tạo hồ sơ.
- **Lưu trữ** Tùy chọn trích xuất nằm trong JSONB của job, trạng thái rà soát trong JSONB bản nháp. Tệp nguồn và điểm định vị dùng lưu trữ hiện có. Không thêm migration hay dependency. Các bước tiếp tục dùng Apache POI, JDBC, HTTP client của JDK và Jackson hiện có.

## 8. Ảnh hưởng đến Giám đốc

Đối chiếu với HEAD xác nhận `directorAccounts.jsx`, `directorProjects.jsx`, `directorReporting.jsx`, `directorSchedules.jsx`, `director.css` và `main.jsx` khớp commit nền. Truy vấn dành cho Giám đốc trong `Progress.java` tiếp tục dùng điều kiện HEAD. Phần hiệu chỉnh trang tự động của List chỉ áp dụng khi màn hình truyền `listRef`. Điều hướng, duyệt lịch, theo dõi nhân viên, thống kê và báo cáo Giám đốc chưa được chạy hồi quy.

## 9. Bảo toàn Liquid Glass

Đã đối chiếu skill `glass-liquid` hiện có và cấu trúc gói `glass-liquid.zip` người dùng cung cấp. Wizard giữ cách dùng token bề mặt, viền, bóng, chữ và màu nhấn của TARGET. Theme Customizer, wallpaper, accent, Frost/Smoke, font, Sidebar/Topbar và tài nguyên icon khớp HEAD. Kiểm tra trực quan ở các theme và viewport vẫn là **NOT_TESTED**.

## 10. Bảo toàn Render và Vercel

Docker Compose, Dockerfile, tài liệu và cấu hình triển khai, proxy API và `vercel.json` khớp HEAD. Gateway có thay đổi có chủ đích cho route inspect của DRS. Các khóa cấu hình AI thuộc ứng dụng DRS, trong đó `DRS_AI_ENABLED` mặc định `false`. Không có thao tác triển khai. Hành vi multipart, timeout và giới hạn tải tệp qua hạ tầng vẫn là **NOT_TESTED**.

## 11. Khác biệt nghiệp vụ cần xác nhận

- **NEED_CONFIRMATION · Q13** TARGET ghi chưa kích hoạt AI/OCR. SOURCE ghi phê duyệt ngày 04/12/2026 trong phạm vi của nó. Việc bật Gemini cho TARGET và loại dữ liệu được phép xử lý cần quyết định của chủ dự án. Mã nguồn yêu cầu cờ máy chủ, khóa và opt-in theo từng lần nhập.
- **NEED_CONFIRMATION** Gom người cùng tên và kế thừa dòng cha–con là lựa chọn tắt mặc định. Ưu tiên một mã hồ sơ chính thức khi định danh. Chính sách xử lý người trùng tên, đất công, thửa đồng sử dụng hoặc trường thiếu theo mẫu từng loại hồ sơ cần chốt trong UAT.
- **NEED_CONFIRMATION** Với bản nháp bị gắn `NOT_FOUND`, logic rà soát hiện tại yêu cầu bổ sung các trường cốt lõi để gỡ cảnh báo. Dòng hợp lệ của luồng cũ không bị áp điều kiện thiếu thửa hoặc diện tích khi không có cảnh báo. Tên 12 bước, KPI, công thức tiến độ, đúng/quá hạn và xử lý thu hồi đất giữ theo TARGET.
- **NEED_CONFIRMATION** Dòng Word bị Gemini nhận định là đoạn phi dữ liệu có thể được bỏ khỏi bản nháp theo hành vi SOURCE. Tệp nguồn vẫn được giữ. Cần xác nhận cách xử lý tiêu đề, đoạn mô tả và nội dung không có bảng với bộ mẫu nghiệp vụ.

## 12. Các vấn đề còn tồn tại

- **PARTIAL** Tổng hợp cảnh báo và tìm trùng theo toàn lô vẫn đọc qua API phân trang. Đây là điểm cần đo trên lô lớn. Có thông báo khi tải tổng hợp thất bại, và danh sách trang vẫn dùng luồng riêng.
- **PARTIAL** Hợp nhất giữ dòng chính, tài liệu gốc và vị trí nguồn của dòng chính. Nó không hiển thị nhiều vị trí nguồn trên một dòng hợp nhất. Chỉ nên dùng khi đã xác định trùng và các dữ liệu có thể hợp nhất. Những ca xung đột trả lỗi để người dùng xử lý.
- **NOT_TESTED** Chưa có kết quả chạy backend, frontend, kiểm thử tích hợp hoặc nghiệm thu. Chưa kết luận hồi quy Giám đốc. T27 vẫn chờ UAT và quyết định của chủ dự án.

## 13. Hạng mục chưa kiểm thử

- Từng định dạng tệp, tệp tối đa và tệp lỗi, nhiều sheet, TCVN3, ánh xạ lưu và tái sử dụng, sửa dòng, xác nhận từng phần và tra cứu nguồn.
- Không có khóa AI, AI bị tắt, opt-in, timeout, lỗi phản hồi, đối chiếu sai một ký tự, yêu cầu rà soát lại và xác nhận với dòng lỗi.
- Hai phiên sửa cùng revision, retry khóa tải/khóa xác nhận, đổi hoặc mất tư cách thành viên khi job đang chạy, truy cập chéo lô hoặc hồ sơ, phân công và quyền Giám đốc.
- Danh sách bước với hồ sơ đã từ chối trước đó, điều hướng quay lại, giữ lọc/trang sau cập nhật, xem lý do và lịch sử.
- Hồi quy Giám đốc và Auth, responsive, Frost/Smoke và các wallpaper/accent, tích hợp qua Gateway, Render/Vercel và Vercel API proxy.

## 14. Rollback an toàn

1. Trước khi rollback, lưu riêng bản diff nhị phân của working tree và sao lưu sáu tệp chưa theo dõi được liệt kê ở phần 6, kể cả báo cáo. Lưu cả diff staged nếu Git status lúc đó có thay đổi. Kiểm tra bản sao đọc được.
2. Muốn bỏ một bản sửa, dùng diff để chọn hunk và kiểm tra bản vá đảo chiều với `git apply --reverse --check` trước. So sánh riêng với phần Carbon tại đầu phiên vì các thay đổi cùng nằm trong working tree hiện tại. Đảo chiều toàn bộ diff so với HEAD sẽ gỡ cả phần Carbon.
3. Khi cần ngưng gửi Gemini, tắt `DRS_AI_ENABLED` trong cấu hình của môi trường được phép. Bộ đọc chuẩn tiếp tục qua luồng hiện có.
4. Không có migration cần hạ phiên bản. Trước khi đưa mã về phiên bản cũ ở môi trường có người dùng, kiểm tra các lô đang xử lý và các job chờ. Giữ tệp nguồn, DB, lô đã xác nhận và dữ liệu nghiệp vụ để đối soát riêng.

## 15. Đối chiếu Git cuối cùng

- Nhánh `feat/employee-workflow-integration`, HEAD `f88aa95`, vùng staged trống. Có 21 tệp theo dõi đã sửa với 3.717 dòng thêm và 423 dòng xóa. Có 6 tệp chưa theo dõi gồm năm tệp của Carbon và báo cáo này. Thống kê Git của tệp theo dõi chưa tính sáu tệp đó.
- `git diff --check` trả mã 0. Phân tích cú pháp bằng trình phân tích có sẵn đọc thành công năm tệp JSX, ba hợp đồng JSON và `app.css`. Kiểm tra diff theo danh sách tệp được bảo vệ trả mã 0.
- Phiên này chỉ thực hiện kiểm tra tĩnh, không chạy test, build, ứng dụng, Docker, cài dependency, seed, triển khai, truy cập DB, commit, push hay merge. Không chỉnh SOURCE.

