# Kế hoạch triển khai

**28/11/2026 · Đã phê duyệt kế hoạch.** Các quyết định tạm thời cho MVP local và bằng chứng triển khai được ghi tại [ASSUMPTIONS.md](ASSUMPTIONS.md) và [IMPLEMENTATION_PROGRESS.md](IMPLEMENTATION_PROGRESS.md).

## 1. Căn cứ, phạm vi và kết luận

- **PT** là `01_Phan_tich_he_thong_v0.1.md` tại Downloads, 945 dòng. Đã đọc Chương 2, đặc tả, biểu đồ và ma trận cuối chương.
- **TK** là `02_Thiet_ke_he_thong_v0.1.md` tại Downloads, 1.728 dòng. Đã đọc Chương 3, kiến trúc, mô hình dữ liệu, API, wireframe và ma trận cuối chương.
- Cả hai nguồn là bản dự thảo v0.1 ngày 28/11/2026. Kế hoạch lấy nội dung hiện có làm căn cứ đối chiếu và đưa các điểm Q/D ra xin xác nhận. Các tiêu chí dưới đây là tiêu chí dự kiến cho lần triển khai được duyệt.
- Giám đốc quản lý tài khoản trong phạm vi, xem kết quả chỉ đọc, duyệt lịch, xem thống kê và nhận cảnh báo/báo cáo. Nhân viên ghi nhận phần việc sau họp offline, tạo/tham gia dự án, nhập dữ liệu, gửi lịch và cập nhật đúng người/bước. Admin cấp tài khoản theo phạm vi Q12. Bộ lập lịch nội bộ kích hoạt tác vụ. AI là tùy chọn theo Q13.
- Website theo dõi vận động và tiến độ. Quy trình pháp lý, quyết định thu hồi đất, cổng người dân và chức năng giao việc trực tuyến nằm ngoài phạm vi.
- Có thể triển khai theo kiến trúc TK bằng React, Spring Boot, Spring Security, Spring Cloud Gateway, PostgreSQL, Apache POI, REST và worker của DRS. Local dùng một instance PostgreSQL với vùng dữ liệu/tài khoản tách theo service. Các tiến trình chạy độc lập. Mức sẵn sàng thực tế cần kiểm chứng bằng mẫu Office, thử đồng thời, tải đại diện và phục hồi. Thiết kế hiện đủ để lập kế hoạch, còn các quyết định bên dưới chi phối migration, API và nghiệm thu.

## 2. Tính nhất quán của thiết kế

| Luồng | Đối chiếu PT và TK | Kiểm chứng khi triển khai |
| --- | --- | --- |
| Tài khoản và quyền | BR01 và UC01–07 khớp ranh giới Auth/Gateway. Gateway kiểm tra JWT, service quyết định quyền đối tượng và trạng thái phiên. | T04–T07, T11. Thử phiên cũ sau logout/reset, truy cập sai vai trò và fail closed. |
| Dự án, người và thửa | BR02–05 và UC09–12 khớp quan hệ membership, project_citizen, parcel, assignment và receipt. FK ghép giữ các bản ghi cùng dự án, unique partial giới hạn một nhân viên phụ trách hiện hành cho mỗi người dân trong dự án. | T08, T10, T14–T15. Kiểm chứng rollback và replay khi mất phản hồi. |
| Nhập tài liệu | UC11 tạo batch/job và bản nháp thuộc DRS, UC12 mới yêu cầu Project ghi dữ liệu chính thức. POI trước, AI tùy điều kiện, giữ nguồn từng trường. | T12–T16. Kiểm chứng upload và parser trên mẫu đại diện, lỗi POI/AI và quyền truy cập. |
| Lịch và kết quả | BR06–08, UC13–17 khớp lịch theo scope/revision, 12 bước, dữ liệu bước độc lập theo project_citizen và step_no. Kết quả và lịch sử ghi cùng giao dịch. | T17–T21. Kiểm tra trước start, tại mốc biên đã duyệt, chồng lịch, quá hạn, bước trước chưa hoàn thành. |
| Tiến độ và thống kê | BR09 dùng 100 × G/N theo số người duy nhất, đúng bước và phạm vi. Chưa có kết quả tương đương GRAY. N=0 là chưa xác định, dùng số chưa làm tròn khi so sánh. TK truy vấn thửa riêng để tránh nhân số đếm. | T20, T22. Bộ mẫu có nhiều thửa/người và nhiều dự án, có trường hợp thiếu dữ liệu. |
| Cảnh báo và báo cáo | BR10 tách cảnh báo dưới chỉ tiêu với màu đỏ. BR11 và TK dùng khóa kỳ, snapshot và gửi qua kênh được duyệt. Cập nhật nguồn sau chốt giữ nguyên báo cáo đã lưu. | T23–T25. Kiểm tra P=100%, P<50% sau hạn, P=50%, 60% dưới chỉ tiêu nếu có, N=0, retry và kỳ bị bỏ lỡ. |

### Các quyết định nghiệp vụ từ nguồn

Mỗi Q còn chờ quyết định của khách hàng hoặc người được ủy quyền. T00 ghi người quyết định, câu trả lời, ví dụ nghiệm thu, tham chiếu phê duyệt và phạm vi bản bàn giao. Bảng chỉ nêu task chịu ảnh hưởng trực tiếp. Phụ thuộc gián tiếp xem [DEPENDENCY_MAP.md](DEPENDENCY_MAP.md).

| Mã | Cần xác nhận | Task |
| --- | --- | --- |
| Q01 | Tên và thứ tự chính thức của 12 bước là gì? Xác nhận danh mục hoặc xác nhận giữ nhãn số. | T18, T21 |
| Q02 | Ai xác nhận đủ điều kiện tham gia sau họp? Chốt khóa dự án, chuẩn hóa, điều kiện tạo và dữ liệu ứng viên được phép lộ. | T08 |
| Q03 | Lịch chung dự án hay riêng thành viên? Nếu chung, ai được tạo/gửi khi có nhiều thành viên? Nếu riêng, đọc toàn dự án theo lịch nào? | T17 |
| Q04 | Có trả lại, từ chối hoặc sửa sau duyệt không? Ai có quyền, lịch cũ và hạn/cảnh báo xử lý thế nào? Chốt trạng thái và chuyển phiên bản nếu có. | T17 |
| Q05 | Trường định danh người dân nào hợp lệ và được phép dùng? Xử lý thiếu, trùng và trường hợp chỉ trùng tên/địa chỉ thế nào? | T10, T14 |
| Q06 | Tiến độ tổng là số bước đạt/12 hay trung bình 12 tỷ lệ, hay công thức khác được duyệt? Bước thiếu dữ liệu và trạng thái dự án tính thế nào? | T22, T24 |
| Q07 | Chốt mẫu số, kỳ thống kê, dự án đủ điều kiện và trọng số khi tính tỷ lệ nhân viên. | T22 |
| Q08 | Thành công tính theo người duy nhất, theo bước hay lượt? Thế nào là thành công toàn quy trình và xử lý đồng hạng ra sao? | T22 |
| Q09 | Chỉ tiêu dựa trên % hay số người, đặt theo bước và phạm vi nào? Màu cho các trường hợp còn lại, gồm 50–<100% sau hạn, là gì? | T20, T23 |
| Q10 | Chốt ranh giới kỳ tuần, giờ chốt, giờ gửi thứ Năm, múi giờ và chính sách xử lý chậm/mất kỳ. | T24 |
| Q11 | Chốt kênh và người nhận, quyền xem chi tiết/lịch sử, thời hạn lưu và có đưa vướng mắc vào báo cáo hay không. | T23–T25 |
| Q12 | Admin được cấp các vai trò nào, có quyền xem tối thiểu hoặc quyền khác không? Chính sách vô hiệu, xóa và xử lý tài khoản còn công việc là gì? | T07, T11 |
| Q13 | Chốt bộ mẫu Word/Excel và quyền sử dụng, ngoại lệ OCR nếu có, có dùng AI không, mô hình/nơi chạy và chính sách dữ liệu. | T13, T16 |
| Q14 | Ai sửa dữ liệu chính thức, ai phê duyệt chuyển giao? Chốt rút khỏi dự án, nhân viên nghỉ việc, mốc lịch sử và cách xác định phạm vi/mẫu số sau thay đổi. | T10, T11, T14, T22, T24 |

### Các điểm cần chốt khi chuyển thiết kế thành hợp đồng triển khai

D là mã theo dõi đề xuất của kế hoạch. Điểm có tác động nghiệp vụ cần xác nhận với người có thẩm quyền trong hồ sơ Q tương ứng.

| Mã | Chủ đề | Phát hiện và việc cần chốt | Nhóm xử lý dự kiến | Task |
| --- | --- | --- | --- | --- |
| D01 | Quyền và phiên | PT UC03/04/07, TK Bảng 3.2, 3.23–3.33, Hình 3.24. Quyền xem Admin phụ thuộc Q12; read/list hiện thiếu trường chi tiết sửa nhân viên. Chốt DTO, cấp mật khẩu an toàn, nhận diện session trên access token, phân biệt logout một phiên với reset toàn bộ, rotate và truy cập nội bộ theo token hay accountId. Chốt Auth xử lý thế nào khi Project không kiểm tra được phần việc. | Tech Lead + nghiệp vụ tài khoản + bảo mật | T04, T06, T11 |
| D02 | Idempotency và định danh dự án | TK Bảng 3.6/3.35 yêu cầu Idempotency-Key nhưng chưa có cách lưu biên nhận cho tạo dự án; chuẩn hóa identityKey server-side và chốt phạm vi key/hash/replay. Không dựa vào tên làm khóa hoặc nhầm unique dự án với idempotency. | Project + nghiệp vụ dự án | T08 |
| D03 | Định danh thửa và tính diện tích | PT BR05, TK Bảng 3.10. Chốt khóa thửa, đơn vị/quy đổi, liệu diện tích 0 hợp lệ và cách hiển thị tổng thiếu. Kiểm chứng trùng thửa trên nhiều lô, cùng số thửa ở tờ bản đồ khác và người cùng tên. Chốt quy tắc gắn nguồn bền vững qua hai service, thời hạn truy vết. | Project + nghiệp vụ đất đai | T10, T14 |
| D04 | Upload, tệp và trạng thái | TK §3.1.3/Bảng 3.18, 3.55–3.57. Chốt định dạng thực tế, giới hạn và bảo vệ kho tệp, cách chống trùng khi upload chưa có cấu trúc key riêng, và xem nguồn từ raw/locator hay truy cập tệp gốc qua quyền. Chốt đối soát tệp mồ côi khi DB hoặc worker lỗi. | DRS + bảo mật + nghiệp vụ nhập | T13 |
| D05 | Ranh giới xác nhận nhập | PT UC12 và TK Bảng 3.51, 3.60 cho chọn confirmedRowIds, rollback cả lần xác nhận khi lỗi nhưng trạng thái CONFIRMED chưa mô tả dòng chưa chọn. Chốt vòng đời lô/dòng, trạng thái lỗi hoặc quay về REVIEW, payload revision bất biến và tra cứu receipt hay replay cùng key. Chốt chống ghi thửa trùng khi xác nhận revision mới. | Project + DRS + nghiệp vụ nhập | T14, T15 |
| D06 | Lịch, thời gian và hợp đồng đọc | PT BR06–07/UC13–16, TK Bảng 3.37–3.45, Hình 3.10–3.13, 3.21. Chốt có nháp thiếu bước không, lấy ID/dữ liệu nháp khi mở lại, trạng thái chưa có lịch/chờ duyệt, dữ liệu đếm dự án đang làm của mỗi nhân viên, bắt buộc stepNo và scope với chi tiết thửa. Chốt độ chính xác ngày/giờ và biên start/end thống nhất UI, API, job, gồm đề xuất now > end. | Project + React + nghiệp vụ lịch | T09, T17–T20 |
| D07 | Mốc thời gian của số liệu | TK §3.2.4, Bảng 3.47–3.48, 3.52–3.53. Snapshot đọc nhất quán tại lúc truy vấn không tự tái tạo dữ liệu tại cutoff quá khứ. Chốt ngữ nghĩa asOf/cutoff, thời điểm lọc lịch sử, tiêu chí dự án đang thực hiện trong tuần, nguồn lịch sử đủ cho replay hay xử lý kỳ trễ đã duyệt. Đồng bộ công thức và thời điểm giữa dashboard, cảnh báo, báo cáo. | Project + DRS + nghiệp vụ thống kê | T22, T24 |
| D08 | Hợp đồng REST và Gateway | TK §3.1.2/3.3. Bảng 3.1 phân ownership nhưng import dùng prefix /projects. Chốt định tuyến cụ thể, schema lỗi/phân trang (gồm metadata thống kê), null và 403/404 nhất quán, timeout, version/If-Match và danh tính caller. Đối chiếu thực thể chạm trực tiếp với liệt kê gộp trong Bảng 3.65, đặc biệt UC11 và UC20. | Tech Lead + các service | T01, T03 |
| D09 | Tác vụ và thông báo | TK §3.1.4 và Bảng 3.20–3.22/3.61–3.64. Chốt chính sách lease/retry và chống worker cũ, khóa cảnh báo không trùng mỗi phạm vi và phiên bản lịch, trường hợp quyền người nhận thay đổi, lưu nhận diện kỳ/múi giờ và trạng thái gửi. Chốt cách mở báo cáo hiện tại nếu lịch sử tắt. | DRS + Project + nghiệp vụ báo cáo | T12, T23–T25 |
| D10 | Chuẩn môi trường và nghiệm thu | PT NFR01–09, TK §3.1–3.2. Chọn phiên bản tương thích của stack, cách tách database/schema local, cấu hình mật khẩu/JWT/TLS/giới hạn, ngưỡng sau đo tải, RPO/RTO, retention và môi trường bàn giao. Ghi rõ điều kiện nào cần trước phase nền tảng và điều kiện nào cần trước bàn giao. | Tech Lead + vận hành + bảo mật | T02, T04, T26, T27 |

## 3. Phase, task và tiêu chí hoàn thành

Vai trò phụ trách là đề xuất phân công, chưa gán cá nhân. Chuẩn bị hợp đồng và fixture có thể thực hiện theo lát cắt sau G0. Một task chỉ đóng khi có bằng chứng, qua đánh giá và đạt tiêu chí tương ứng. Nếu chủ dự án phê duyệt một phương án giới hạn phạm vi, cập nhật lại các task và nghiệm thu liên quan trước khi làm.

### Phase 0 — Phân tích và phê duyệt

**G0 đạt khi** kế hoạch được phê duyệt. Mỗi điểm cần xác nhận có người chịu trách nhiệm và tiêu chí. Hợp đồng được chốt cho lát cắt sẽ triển khai đầu tiên.

| Mã | Công việc | Phụ trách dự kiến | Điều kiện bổ sung | Tiêu chí hoàn thành |
| --- | --- | --- | --- | --- |
| T00 | Duyệt kế hoạch và ghi quyết định | Chủ dự án + nghiệp vụ | Phê duyệt của chủ dự án | Có phê duyệt kế hoạch bằng văn bản, người quyết định và hồ sơ Q/D với phạm vi, căn cứ, tiêu chí xác nhận. Điểm chưa chốt có chủ xử lý và task bị ảnh hưởng. |
| T01 | Chốt hợp đồng và kịch bản nghiệm thu | Tech Lead + QA | G0, D01–D03, D06–D09 theo lát cắt | Đối chiếu thiết kế với từng API, payload, lỗi, quyền, trạng thái và kịch bản âm. Có bản hợp đồng theo phiên bản và bộ dữ liệu giả lập. Phần chưa chốt đánh dấu và chỉ tích hợp khi đủ điều kiện. |

### Phase 1 — Nền tảng và tài khoản

**G1 đạt khi** React qua Gateway gọi Auth, có quyền DB tách biệt, kiểm tra phiên và phân quyền. Phần Admin chỉ nghiệm thu theo Q12.

| Mã | Công việc | Phụ trách dự kiến | Điều kiện bổ sung | Tiêu chí hoàn thành |
| --- | --- | --- | --- | --- |
| T02 | Khởi tạo bốn tiến trình backend, React và PostgreSQL local | Nền tảng | D10 phần môi trường | Có hướng dẫn chạy local, kiểm tra sức khỏe từng thành phần, cấu hình ngoài mã, phân tách quyền DB và migration theo service. Chạy lại trên môi trường sạch. |
| T03 | Gateway, hợp đồng REST và quan sát | Nền tảng | D08 | Định tuyến đúng /api/v1 kể cả đường dẫn import do DRS sở hữu. /internal/v1 chỉ truy cập nội bộ. Lỗi chuẩn, phân trang, request ID, timeout và log đã lọc được kiểm chứng qua các hop. |
| T04 | Phiên và xác thực liên service | Auth | D01, D10 phần bảo mật | Login/refresh/logout, JWT và phiên có thu hồi, refresh xoay vòng nguyên tử, băm có salt, rate limit và audit. Chứng minh token cũ bị từ chối theo phạm vi thu hồi, Auth lỗi thì fail closed và caller nội bộ sai bị chặn. |
| T05 | Đăng nhập và khung giao diện theo vai trò | Auth + React | — | Tài khoản cấp sẵn vào đúng giao diện. Lỗi xác thực chung, đăng xuất xóa phiên client và xử lý lỗi máy chủ theo UC02. Không có đăng ký công khai. Điều hướng Giám đốc có ba mục chính và các tiện ích riêng. |
| T06 | Quản lý tài khoản theo quyền Giám đốc | Auth + React | D01 phần hồ sơ/cấp mật khẩu | Danh sách phân trang/lọc, tạo Nhân viên, xem/sửa hồ sơ cá nhân hoặc sửa Nhân viên, reset trong phạm vi. Có kiểm thử cấp sai role, trùng username, version cũ, audit và thu hồi phiên khi reset. Response không chứa bí mật. |
| T07 | Cấp tài khoản và phạm vi Admin | Auth + React | Q12 | Admin chỉ có màn/quyền được duyệt, tạo đúng vai trò cho phép. Nếu quyền xem tối thiểu được duyệt, kiểm thử phạm vi/trường trả về. Gọi API nghiệp vụ trực tiếp bị từ chối. |

### Phase 2 — Dự án và dữ liệu nghiệp vụ

**G2 đạt khi** các ràng buộc dự án, thành viên, người dân, thửa, trách nhiệm được kiểm thử. Giám đốc xem được phạm vi đúng theo nhân viên. UC07 theo quyết định riêng.

| Mã | Công việc | Phụ trách dự kiến | Điều kiện bổ sung | Tiêu chí hoàn thành |
| --- | --- | --- | --- | --- |
| T08 | Dự án và membership | Project | Q02, D02 | Ứng viên chỉ trả thông tin được phép. Tạo dự án + membership + audit nguyên tử. Tham gia theo cơ chế duyệt, gọi lại không thêm membership trùng. Thử hai yêu cầu tạo cùng khóa, cùng idempotency key và lỗi giữa giao dịch. |
| T09 | Dự án của tôi, tạo/tham gia và Giám đốc xem nhân viên | Project + React | D06 phần danh sách | Nhân viên xem đúng dự án của mình. Giám đốc mở nhân viên, lọc dự án theo người đã chọn, xử lý rỗng/lỗi. Không đính kèm dữ liệu người dân vào ứng viên và không có giao việc trực tuyến. |
| T10 | Người dân, thửa, trách nhiệm và nguồn | Project | Q05, Q14 phần vòng đời/phạm vi, D03 | Migration bảo vệ quan hệ cùng dự án, nhiều thửa riêng, một trách nhiệm hiện hành và lịch sử. Mẫu kiểm thử gồm người ở nhiều dự án, nhiều thửa, diện tích thiếu và hai thành viên tranh chấp. |
| T11 | Vô hiệu hóa và kiểm tra phần việc | Auth + Project + React | Q12, Q14, D01 phần vô hiệu | Luồng theo quyết định đã duyệt. Nếu chọn vô hiệu, tích hợp active-work, xác nhận cảnh báo, thu hồi phiên, giữ lịch sử và kiểm thử Auth/Project lỗi ở biên theo chính sách đã duyệt. |

### Phase 3 — Nhập tài liệu

**G3 đạt khi** tệp đến bản nháp rồi xác nhận chính thức qua REST, có nguồn, chống trùng và đối soát khi retry. AI theo Q13.

| Mã | Công việc | Phụ trách dự kiến | Điều kiện bổ sung | Tiêu chí hoàn thành |
| --- | --- | --- | --- | --- |
| T12 | Job bền vững dùng chung cho DRS | DRS | D09 phần job | Claim bằng khóa hàng, lease/heartbeat, retry có hạn, FAILED và đối soát khi khởi động. Nhiều worker không hoàn tất trùng. Worker đã mất lease không thể chốt kết quả của lần claim mới. |
| T13 | Upload riêng tư và trích xuất POI | DRS | Q13 phần bộ mẫu, D04 | Membership được kiểm tra. Tệp, batch và job được đối soát khi lỗi một phần. Kiểm thử giới hạn tải, magic bytes, tệp Office bất thường, retry, trùng key và quyền đọc. Bản nháp có locator từng trường, raw và giá trị chuẩn hóa. |
| T14 | Validate và commit dữ liệu nhập | Project | Q05, Q14 phần xử lý ngoại lệ, D03, D05 | Xác minh actor và membership lúc ghi. Lỗi một dòng rollback cả tập xác nhận. Receipt, audit và dữ liệu commit cùng giao dịch. Replay cùng hash trả kết quả cũ, khác hash trả 409, hai nhân viên tranh chấp tối đa một thành công. |
| T15 | Xem, hiệu chỉnh và xác nhận bản nháp | DRS + React | D05 | Kiểm tra chủ lô, nguồn, revision, cảnh báo và dòng được chọn, trả 202 rồi theo dõi kết quả. Thử sửa đồng thời, mất phản hồi sau commit, worker khởi động lại, lô có cả dòng được chọn và dòng còn lại. |
| T16 | Tích hợp AI có điều kiện | DRS | Q13 | Nếu được duyệt, POI chạy trước, AI chỉ chuẩn hóa có nguồn và null cho dữ liệu thiếu. Kiểm thử output lỗi, cách ly dữ liệu và fallback. Nếu quyết định không dùng AI, lưu bằng chứng POI-only và AI bị khóa. |

### Phase 4 — Lịch và kết quả vận động

**G4 đạt khi** luồng từ nhập dữ liệu đến duyệt lịch, xem 12 bước và cập nhật đúng phạm vi đạt kiểm thử đầu cuối.

| Mã | Công việc | Phụ trách dự kiến | Điều kiện bổ sung | Tiêu chí hoàn thành |
| --- | --- | --- | --- | --- |
| T17 | Lịch nháp, gửi và phê duyệt | Project | Q03, Q04, D06 phần thời gian/lịch | Kiểm tra 12 bước, start ≤ end, cho phép chồng mốc. Đúng scope, đúng version, SUBMITTED và APPROVED được bảo vệ. Kiểm thử duyệt đồng thời, rollback và audit. |
| T18 | Biểu mẫu lịch và danh sách chờ duyệt | React | Q01, D06 phần đọc lịch | Nhân viên mở/lưu/gửi đúng lịch. Giám đốc xem và duyệt bản cụ thể, xử lý version cũ, hủy và trạng thái chờ. Lịch hiệu lực khóa các ô theo quyền. |
| T19 | Kết quả theo bước và lịch sử | Project | D06 phần thời gian | Validate scope, lịch và assignment khi đọc/ghi. Phiên bản 0 dùng cho bản ghi mới. RED yêu cầu ghi chú. History nguyên tử, kiểm thử ghi đồng thời, sai người, sai bước, bước trước chưa xong, trước start và quá hạn. |
| T20 | Danh sách bước, người dân, thửa và chỉ số gốc | Project | D06 phần hợp đồng đọc, Q09 phần màu đã duyệt | API trả quyền truy cập, số đếm G/N, tỷ lệ, quá hạn và màu theo hợp đồng. Mẫu số 0 hiển thị chưa xác định. Đối chiếu người duy nhất, thửa tính riêng, trạng thái mặc định GRAY; thử gọi trực tiếp chi tiết thửa qua sai bước/scope. |
| T21 | Theo dõi và cập nhật vận động đầu cuối | React + QA | Q01 | Từ nhập dữ liệu và duyệt lịch đến xem đủ 12 bước, chi tiết và sửa đúng phạm vi. Giám đốc chỉ đọc, bước tương lai không mở, quá hạn vẫn thao tác. Có nhãn kèm màu, ghi chú đỏ và phục hồi sau 409. |

### Phase 5 — Thống kê, cảnh báo và báo cáo

**G5 đạt khi** số liệu đối soát được, cảnh báo và báo cáo có khóa chống trùng, thông báo đúng người, quy tắc kỳ và cutoff đã xác nhận.

| Mã | Công việc | Phụ trách dự kiến | Điều kiện bổ sung | Tiêu chí hoàn thành |
| --- | --- | --- | --- | --- |
| T22 | Tiến độ tổng, thống kê và xếp hạng | Project + React | Q06–Q08, Q14 phần lịch sử, D07 | Hai nhóm thống kê với bộ lọc, lịch sử, thời điểm và định nghĩa. Bộ dữ liệu vàng đối soát trọng số, kỳ, đồng hạng, người duy nhất và N=0. Chỉ số chưa duyệt theo biểu diễn null/chưa xác định đã duyệt và không xếp hạng chính thức. |
| T23 | Cảnh báo quá hạn | Project + DRS | Q09, Q11 phần kênh, D09 | Tính mốc hết hạn và dưới chỉ tiêu độc lập màu. Thử dưới/bằng/trên ngưỡng, thiếu mẫu số, retry và nhiều người nhận. Mỗi sự kiện có khóa chống trùng và không khóa bước. |
| T24 | Snapshot và báo cáo thứ Năm | Project + DRS | Q10–Q11, D07, D09 | Nguồn nhất quán, kỳ/cutoff đúng, dự án rỗng có giải thích, lỗi nguồn không phát hành báo cáo thiếu. Snapshot giữ nguyên khi nguồn đổi. Kiểm thử trễ kỳ, retry sau commit và trạng thái gửi đúng kênh. |
| T25 | Xem thông báo và báo cáo | DRS + React | Q11, D09 phần quyền đọc | Giám đốc chỉ thấy thông báo của mình, đánh dấu đọc độc lập với gửi. Báo cáo hiển thị thời điểm và định nghĩa. Chi tiết và lịch sử theo quyền đã duyệt, có kiểm thử gọi trực tiếp ID không có quyền. |

### Phase 6 — Nghiệm thu và bàn giao

**G6 đạt khi** có bằng chứng FR/BR/UC/NFR, diễn tập phục hồi, UAT theo ba vai trò và quyết định bàn giao.

| Mã | Công việc | Phụ trách dự kiến | Điều kiện bổ sung | Tiêu chí hoàn thành |
| --- | --- | --- | --- | --- |
| T26 | Kiểm thử tích hợp và đánh giá vận hành | QA + các service | D10 | Có bằng chứng FR/BR/UC/NFR, các luồng âm, lỗi mạng, mất lease, đồng thời, TLS và bảo mật dữ liệu. Đo p95/throughput/tài nguyên trên dữ liệu đại diện. Khôi phục cô lập DB, tệp và khóa, đối chiếu quan hệ và lịch sử. |
| T27 | UAT và quyết định bàn giao | Chủ dự án + QA + vận hành | D10 và toàn bộ quyết định thuộc bản bàn giao | Ba vai trò nghiệm thu bằng dữ liệu được phép. Mỗi Q/D thuộc phạm vi có quyết định hoặc trạng thái loại khỏi bản được phê duyệt. Có biên bản UAT, runbook, bằng chứng diễn tập phục hồi và quyết định phát hành của chủ dự án. |

## 4. Truy vết nghiệm thu

| Yêu cầu | Use Case | Task kiểm chứng chính |
| --- | --- | --- |
| FR01 | UC01–02 | T04–T05 |
| FR02 | UC03–07 | T06–T07, T11 |
| FR03 | UC08, UC15–16 | T05, T09, T20–T21 |
| FR04 | UC09–10 | T08–T10, T14 |
| FR05 | UC11–12 | T12–T16 |
| FR06 | UC12 | T10, T14–T15, T20 |
| FR07 | UC13 | T17–T18 |
| FR08 | UC14 | T17–T18 |
| FR09 | UC15–16 | T17, T19–T22 |
| FR10 | UC17 | T19–T21 |
| FR11 | UC18–19 | T22 |
| FR12 | UC20, UC22 | T23, T25 |
| FR13 | UC21–22 | T24–T25 |

| Quy tắc | Task kiểm chứng chính |
| --- | --- |
| BR01 | T03–T07, T11, T26 |
| BR02 | T08–T09, T21 |
| BR03 | T10, T14, T19 |
| BR04 | T13–T16 |
| BR05 | T10, T14, T20 |
| BR06 | T17–T18 |
| BR07 | T17, T19–T21, T23 |
| BR08 | T19–T21 |
| BR09 | T20, T22–T24 |
| BR10 | T20, T23, T25 |
| BR11 | T24–T25 |

| Phi chức năng | Bằng chứng yêu cầu tại T26 |
| --- | --- |
| NFR01 | Kiểm sai mật khẩu/quyền/phiên, giới hạn login, TLS, audit và kiểm tra log/response. Nguồn T03–T07. |
| NFR02 | Phân trang, EXPLAIN, p95, throughput và tài nguyên khi upload và lập báo cáo nền. Dùng tải và dữ liệu đại diện. Ngưỡng theo D10. |
| NFR03 | Hai nhân viên xác nhận cùng người chỉ tối đa một thành công, cùng bước version cũ bị từ chối, đổi bước khác giữ nguyên bước hiện có. Nguồn T10, T14, T17, T19. |
| NFR04 | API phiên bản và hợp đồng, kiểm tra quyền DB, thay nội bộ xử lý tài liệu giữ hợp đồng, chạy lại không sinh bản trùng. Nguồn T02–T03, T12–T16, T23–T24. |
| NFR05 | Dừng/khởi động worker, kiểm soát lease và retry, mất phản hồi sau commit, lỗi AI giữ nguyên dữ liệu chính thức và lỗi nguồn báo cáo có trạng thái. Nguồn T12–T16, T24. |
| NFR06 | Migration trên bản sao, controller/service/repository, config ngoài mã, truy vết request ID, hợp đồng và kiểm thử. Nguồn T01–T04. |
| NFR07 | Ba vai trò thử UI tiếng Việt, trạng thái có chữ/màu, lọc/tìm kiếm, xử lý lỗi và xác nhận hành động nhạy cảm. Nguồn T05, T06, T09, T15, T18, T21, T22, T25. |
| NFR08 | Thử đọc chéo tệp/ID người dân/thông báo, giảm PII trong log, kiểm soát quyền lưu/xuất/xóa và ngoại truyền AI theo quyết định. Nguồn T03, T13, T16, T20, T25. |
| NFR09 | Khôi phục DB, tệp và khóa/cấu hình cần thiết ở môi trường cô lập, đối chiếu dữ liệu và thực đo RPO/RTO so với mục tiêu đã duyệt. |

Điều kiện bàn giao là T27. Các yêu cầu trong tài liệu nguồn dùng để đối chiếu với các quyết định tạm thời của MVP và bằng chứng triển khai.
