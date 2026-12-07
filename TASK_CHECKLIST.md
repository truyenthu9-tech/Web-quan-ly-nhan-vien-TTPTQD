# Checklist theo dõi triển khai

**Hiện trạng** MVP đã chạy và qua kiểm thử local. T26 đã có bằng chứng local. Phần xác minh hạ tầng triển khai và T27 còn mở.

- Trạng thái đề nghị: Chưa bắt đầu, Đang làm, Bị chặn, Đang kiểm tra, Hoàn thành. Trường hợp không áp dụng cần tham chiếu phê duyệt và nêu ảnh hưởng đến task phụ thuộc.
- Cạnh mỗi task, ghi người phụ trách, trạng thái, chứng cứ và blocker nếu có. Chỉ đánh dấu hoàn thành khi tiêu chí tại [IMPLEMENTATION_PLAN.md](IMPLEMENTATION_PLAN.md) có bằng chứng và được review. Đối chiếu tiền nhiệm tại [DEPENDENCY_MAP.md](DEPENDENCY_MAP.md).

## Phase 0 — Phân tích và phê duyệt

- [x] **T00** Duyệt kế hoạch và ghi quyết định · Phụ trách: Chủ dự án + nghiệp vụ (đề xuất) · Hoàn thành MVP local · ASSUMPTIONS.md và phê duyệt trong chat.
- [x] **T01** Chốt hợp đồng và kịch bản nghiệm thu · Phụ trách: Tech Lead + QA (đề xuất) · Hoàn thành MVP local · contracts và tests/fixtures/office.mjs.
- [x] **G0** Kế hoạch được phê duyệt. Mỗi điểm cần xác nhận có người chịu trách nhiệm và tiêu chí. Hợp đồng được chốt cho lát cắt sẽ triển khai đầu tiên.

## Phase 1 — Nền tảng và tài khoản

- [x] **T02** Khởi tạo bốn tiến trình backend, React và PostgreSQL local · Phụ trách: Nền tảng (đề xuất) · Hoàn thành MVP local · health 8080–8083, 5173, Flyway và kiểm tra cách ly 3 database.
- [x] **T03** Gateway, hợp đồng REST và quan sát · Phụ trách: Nền tảng (đề xuất) · Hoàn thành MVP local · smoke qua Gateway, chặn đường dẫn nội bộ.
- [x] **T04** Phiên và xác thực liên service · Phụ trách: Auth (đề xuất) · Hoàn thành MVP local · TokensTest và smoke đăng nhập/refresh/logout.
- [x] **T05** Đăng nhập và khung giao diện theo vai trò · Phụ trách: Auth + React (đề xuất) · Hoàn thành MVP local · browser.mjs và kiểm thử API client.
- [x] **T06** Quản lý tài khoản theo quyền Giám đốc · Phụ trách: Auth + React (đề xuất) · Hoàn thành MVP local · smoke quyền Giám đốc và bảo mật tài khoản.
- [x] **T07** Cấp tài khoản và phạm vi Admin · Phụ trách: Auth + React (đề xuất) · Hoàn thành MVP local · smoke quyền Admin và giao diện mobile.
- [x] **G1** React qua Gateway gọi Auth, có quyền DB tách biệt, kiểm tra phiên và phân quyền. Phần Admin chỉ nghiệm thu theo Q12.

## Phase 2 — Dự án và dữ liệu nghiệp vụ

- [x] **T08** Dự án và membership · Phụ trách: Project (đề xuất) · Hoàn thành MVP local · smoke mã dự án, replay đồng thời và xác nhận thành viên.
- [x] **T09** Dự án của tôi, tạo/tham gia và Giám đốc xem nhân viên · Phụ trách: Project + React (đề xuất) · Hoàn thành MVP local · smoke phạm vi nhân viên và UI điều hướng trình duyệt.
- [x] **T10** Người dân, thửa, trách nhiệm và nguồn · Phụ trách: Project (đề xuất) · Hoàn thành MVP local · smoke trùng người, phạm vi, diện tích và migration.
- [x] **T11** Vô hiệu hóa và kiểm tra phần việc · Phụ trách: Auth + Project + React (đề xuất) · Hoàn thành MVP local · smoke chặn vô hiệu hóa trước chuyển giao và thu hồi token sau đó.
- [x] **G2** Các ràng buộc dự án, thành viên, người dân, thửa, trách nhiệm được kiểm thử. Giám đốc xem được phạm vi đúng theo nhân viên. UC07 theo quyết định riêng.

## Phase 3 — Nhập tài liệu

- [x] **T12** Job bền vững dùng chung cho DRS · Phụ trách: DRS (đề xuất) · Hoàn thành MVP local · runtime-checks.mjs kiểm tra lease hết hạn, kết hợp smoke worker.
- [x] **T13** Upload riêng tư và trích xuất POI · Phụ trách: DRS (đề xuất) · Hoàn thành MVP local · OfficeReaderTest và smoke hai định dạng.
- [x] **T14** Validate và commit dữ liệu nhập · Phụ trách: Project (đề xuất) · Hoàn thành MVP local · smoke kiểm tra và xác nhận nhập, xung đột người phụ trách.
- [x] **T15** Xem, hiệu chỉnh và xác nhận bản nháp · Phụ trách: DRS + React (đề xuất) · Hoàn thành MVP local · smoke sửa và xác nhận nhiều đợt cùng lô.
- [x] **T16** Tích hợp AI có điều kiện · Phụ trách: DRS (đề xuất) · Hoàn thành MVP local · POI-only theo Q13, riêng giao diện DocumentExtractor.
- [x] **G3** Tệp đến bản nháp rồi xác nhận chính thức qua REST, có nguồn, chống trùng và đối soát khi retry. AI theo Q13.

## Phase 4 — Lịch và kết quả vận động

- [x] **T17** Lịch nháp, gửi và phê duyệt · Phụ trách: Project (đề xuất) · Hoàn thành MVP local · smoke mốc lịch, từ chối, duyệt và quyền.
- [x] **T18** Biểu mẫu lịch và danh sách chờ duyệt · Phụ trách: React (đề xuất) · Hoàn thành MVP local · React biểu mẫu lịch, build React và các API đã chạy trong smoke.
- [x] **T19** Kết quả theo bước và lịch sử · Phụ trách: Project (đề xuất) · Hoàn thành MVP local · smoke quyền, ghi chú đỏ, version, kết quả độc lập theo bước.
- [x] **T20** Danh sách bước, người dân, thửa và chỉ số gốc · Phụ trách: Project (đề xuất) · Hoàn thành MVP local · smoke phạm vi bước, số đếm, thửa và kết quả.
- [x] **T21** Theo dõi và cập nhật vận động đầu cuối · Phụ trách: React + QA (đề xuất) · Hoàn thành MVP local · smoke tích hợp dữ liệu/lịch/kết quả, build và kiểm tra giao diện.
- [x] **G4** Luồng từ nhập dữ liệu đến duyệt lịch, xem 12 bước và cập nhật đúng phạm vi đạt kiểm thử đầu cuối.

## Phase 5 — Thống kê, cảnh báo và báo cáo

- [x] **T22** Tiến độ tổng, thống kê và xếp hạng · Phụ trách: Project + React (đề xuất) · Hoàn thành MVP local · smoke tỷ lệ theo nhân viên, thống kê và quyền.
- [x] **T23** Cảnh báo quá hạn · Phụ trách: Project + DRS (đề xuất) · Hoàn thành MVP local · smoke cảnh báo dưới chỉ tiêu 100% sau hạn.
- [x] **T24** Snapshot và báo cáo thứ Năm · Phụ trách: Project + DRS (đề xuất) · Hoàn thành MVP local · ReportsTest và smoke chốt snapshot đúng lịch sử.
- [x] **T25** Xem thông báo và báo cáo · Phụ trách: DRS + React (đề xuất) · Hoàn thành MVP local · smoke quyền đọc và đánh dấu đã đọc, browser mở báo cáo.
- [x] **T25 bổ sung 07/12/2026** · Phụ trách: React · Review: đối chiếu quyền API thông báo cho Giám đốc và Nhân viên, xác nhận cập nhật badge sau thao tác đọc. Vite build và 6 kiểm thử web đạt; triển khai bản build lên Redmi Note 11, Nginx trả HTTP 200 cho trang và hai asset mới, SHA-256 `index.html` khớp. Chưa kiểm tra thao tác trực tiếp bằng tài khoản Giám đốc trên điện thoại.
- [x] **G5** Số liệu đối soát được, cảnh báo và báo cáo có khóa chống trùng, thông báo đúng người, quy tắc kỳ và cutoff đã xác nhận.

## Phase 6 — Nghiệm thu và bàn giao

- [ ] **T26** Kiểm thử tích hợp và đánh giá vận hành · Phụ trách: QA + các service (đề xuất) · Kiểm thử local đạt. Chờ xác minh yêu cầu vận hành trên môi trường triển khai thực tế. Xem IMPLEMENTATION_PROGRESS.md.
- [ ] **T27** UAT và quyết định bàn giao · Phụ trách: Chủ dự án + QA + vận hành (đề xuất) · Đã lập hồ sơ UAT. Chờ đại diện nghiệp vụ nghiệm thu và quyết định bàn giao.
- [ ] **G6** Có bằng chứng FR/BR/UC/NFR, diễn tập phục hồi, UAT theo ba vai trò và quyết định bàn giao.

## Theo dõi quyết định

| Mã Q/D | Task bị chặn | Người xác nhận | Quyết định hoặc phạm vi được duyệt | Ngày / tham chiếu |
| --- | --- | --- | --- | --- |
| G0 | T00–T27 | Chủ dự án | Kế hoạch đã phê duyệt | Chat 28/11/2026 |
| Q01 | T18, T21 | Chủ dự án và Technical Lead | Có phương án tạm thời cho MVP local | ASSUMPTIONS.md |
| Q02 | T08 | Chủ dự án và Technical Lead | Có phương án tạm thời cho MVP local | ASSUMPTIONS.md |
| Q03 | T17 | Chủ dự án và Technical Lead | Có phương án tạm thời cho MVP local | ASSUMPTIONS.md |
| Q04 | T17 | Chủ dự án và Technical Lead | Có phương án tạm thời cho MVP local | ASSUMPTIONS.md |
| Q05 | T10, T14 | Chủ dự án và Technical Lead | Có phương án tạm thời cho MVP local | ASSUMPTIONS.md |
| Q06 | T22, T24 | Chủ dự án và Technical Lead | Có phương án tạm thời cho MVP local | ASSUMPTIONS.md |
| Q07 | T22 | Chủ dự án và Technical Lead | Có phương án tạm thời cho MVP local | ASSUMPTIONS.md |
| Q08 | T22 | Chủ dự án và Technical Lead | Có phương án tạm thời cho MVP local | ASSUMPTIONS.md |
| Q09 | T20, T23 | Chủ dự án và Technical Lead | Có phương án tạm thời cho MVP local | ASSUMPTIONS.md |
| Q10 | T24 | Chủ dự án và Technical Lead | Có phương án tạm thời cho MVP local | ASSUMPTIONS.md |
| Q11 | T23–T25 | Chủ dự án và Technical Lead | Có phương án tạm thời cho MVP local | ASSUMPTIONS.md |
| Q12 | T07, T11 | Chủ dự án và Technical Lead | Có phương án tạm thời cho MVP local | ASSUMPTIONS.md |
| Q13 | T13, T16 | Chủ dự án và Technical Lead | Có phương án tạm thời cho MVP local | ASSUMPTIONS.md |
| Q14 | T10, T11, T14, T22, T24 | Chủ dự án và Technical Lead | Có phương án tạm thời cho MVP local | ASSUMPTIONS.md |
| D01 | T04, T06, T11 | Technical Lead | Đã áp dụng quyết định kỹ thuật cho MVP local | ASSUMPTIONS.md và contracts |
| D02 | T08 | Technical Lead | Đã áp dụng quyết định kỹ thuật cho MVP local | ASSUMPTIONS.md và contracts |
| D03 | T10, T14 | Technical Lead | Đã áp dụng quyết định kỹ thuật cho MVP local | ASSUMPTIONS.md và contracts |
| D04 | T13 | Technical Lead | Đã áp dụng quyết định kỹ thuật cho MVP local | ASSUMPTIONS.md và contracts |
| D05 | T14, T15 | Technical Lead | Đã áp dụng quyết định kỹ thuật cho MVP local | ASSUMPTIONS.md và contracts |
| D06 | T09, T17–T20 | Technical Lead | Đã áp dụng quyết định kỹ thuật cho MVP local | ASSUMPTIONS.md và contracts |
| D07 | T22, T24 | Technical Lead | Đã áp dụng quyết định kỹ thuật cho MVP local | ASSUMPTIONS.md và contracts |
| D08 | T01, T03 | Technical Lead | Đã áp dụng quyết định kỹ thuật cho MVP local | ASSUMPTIONS.md và contracts |
| D09 | T12, T23–T25 | Technical Lead | Đã áp dụng quyết định kỹ thuật cho MVP local | ASSUMPTIONS.md và contracts |
| D10 | T02, T04, T26, T27 | Technical Lead | Đã áp dụng quyết định kỹ thuật cho MVP local | ASSUMPTIONS.md và contracts |
| D11 | T02, T26–T27 | Người dùng yêu cầu nâng cấp | Java 25.0.5.1 LTS; Maven tests 8/8 đạt; 4 image build và xác nhận JRE 25; launcher local kiểm Java 25; phạm vi tại ASSUMPTIONS.md | Yêu cầu người dùng, 29/11/2026 |

## Mục kiểm khi đóng từng task

- [ ] Đã kiểm điều kiện quyết định và tiền nhiệm của task.
- [ ] Có tài liệu/hợp đồng, thay đổi hoặc bằng chứng phù hợp với đầu ra của task.
- [ ] Có kết quả kiểm tra ca chính, ca âm và các biên áp dụng như đồng thời, retry, quyền hay thời gian.
- [ ] Có người review và ghi kết quả. Cập nhật task phụ thuộc và rủi ro nếu có thay đổi được duyệt.

- [x] Bổ sung theo yêu cầu 29/11/2026: danh sách tất cả người dân, thêm/sửa/xóa theo quyền nhân viên phụ trách. Backend Maven package và frontend Vite build thành công. API tại contracts/public/citizens.json. Chưa chạy kiểm thử hoặc UAT theo yêu cầu chỉ viết logic.

## Kiểm tra A1–A3 ngày 06/12/2026

- [x] **A1** · Project Service · `node tests/integration/progress-regressions.mjs A1` bắt lỗi 5 thay vì 8 trên `3ca1083`. Bản sửa qua các ca hai nhân viên, chuyển hộ, một nhân viên, chưa có phân công, lọc dự án và quyền Giám đốc.
- [x] **A2** · Project Service và kiểm thử giao diện · `node tests/integration/progress-regressions.mjs A2` và `node web/tests/progress-browser.mjs` đạt trên PostgreSQL 18 và Chromium. `3ca1083` bỏ sót hộ RED tại bước 4. Bản sửa đạt tra lý do, lọc RED/GREEN, hành vi bước 5 và quyền chỉ đọc.
- [x] **A3** · Project Service · Chủ dự án chốt quy tắc trong `ASSUMPTIONS.md`. `node tests/integration/progress-regressions.mjs A3` đạt các ca 6/8, tất cả hộ RED, cảnh báo và snapshot theo cutoff. Flyway nâng V6 lên V7 trên cơ sở dữ liệu thử đã có dữ liệu. Đọc lại báo cáo tuần đã lưu cho kết quả giống nhau trong lần kiểm tra DRS local.

## Kiểm tra B1–B4 ngày 06/12/2026

- [x] **B1** · Web · `node web/tests/acceptance-b1-b4.mjs` đạt trên Chromium với 22 hồ sơ. Lưu ở trang 2 giữ bộ lọc và hiện dữ liệu mới. Danh sách Giám đốc giữ trang cuối khi còn một hồ sơ, tự lùi khi trang trống và về trang 1 khi đổi bộ lọc.
- [x] **B2** · DRS và Web · `node tests/integration/import-acceptance.mjs` và `node web/tests/acceptance-b1-b4.mjs` đạt ca sửa mã bản nháp, giữ nguồn, validate, xác nhận, xung đột mã, revision cũ và lỗi lưu tạm thời.
- [x] **B3** · DRS và proxy · Bộ `import-acceptance.mjs` qua Gateway và proxy local đạt giới hạn tệp/multipart/giải nén, dọn tệp khi từ chối, và quyền xem/sửa/kiểm tra/xác nhận theo chủ lô.
- [x] **B4** · Kiểm thử local · Dữ liệu giả hai nhân viên, 3 + 5 hộ, có lịch đã duyệt. Chromium đối chiếu số hộ từng nhân viên với tổng 8 từ API. Giám đốc đọc lý do từ chối ở bước 4. Kiểm tra lỗi đăng nhập, lỗi nhập, quyền chỉ đọc và revision cũ. `node tests/integration/smoke.mjs` đạt 9/9 kịch bản Gateway.

## Kiểm tra C1–C2 ngày 06/12/2026

- [x] **C1** · Project Service và Web · `statistics-regressions.mjs` chạy qua Gateway trên PostgreSQL local với 10 dự án và hai nhân viên mỗi dự án. Với 10 dự án, thống kê nhân viên giảm từ 21 xuống 1 request, trung vị của 5 lần đo sau khởi động từ 67 ms xuống 22 ms. Mốc 1 dự án trên bản cũ là 3 request và 34 ms. Trang thống kê dự án trả nguyên số hộ, diện tích và xếp hạng. Số lệnh truy vấn JDBC theo mã giảm từ 22 xuống 4 với 10 dự án. API danh sách lịch trả `projectName` trực tiếp. Đã kiểm tra bộ lọc, trang rỗng, ngày sai, kích thước trang sai và hồi quy A1–A3.
- [x] **C2** · Web và hợp đồng API · `WorkflowSteps` dùng lớp Liquid Glass hiện có và dùng chung cho Giám đốc và Nhân viên. Đã đối chiếu hợp đồng Project/DRS với Gateway, controller và các ca kiểm thử. Maven verify đạt 25 test, web test đạt 6 test và Vite build thành công. `progress-browser.mjs` đạt trên Chromium ở hai vai trò, xác nhận điều hướng bước 4/5, kết quả RED/GREEN, ghi lý do và quyền chỉ đọc của Giám đốc. Bằng chứng kỹ thuật local. Nghiệm thu chính thức vẫn theo T27.

- [x] **T23/T25 Zalo 08/12/2026** · Phụ trách: Codex theo ủy quyền chủ dự án · getMe và webhook chính thức đạt; chủ dự án xác nhận nhận tin trực tiếp và tin tự động. Fixture ZALO_VERIFY_226232cc40 có Bước 04 đạt 12/20, qua 3 chu kỳ OVERDUE chỉ có một thông báo cho giamdoc và một delivery SENT, attempts=1. Giao diện public hiển thị cảnh báo và badge Giám đốc. Đã dọn tài khoản, phiên, dự án, hồ sơ, kết quả và thông báo/outbox giả. Kiểm thử DRS gồm retry, UNKNOWN, persistence, giờ trưa và webhook đạt. Giờ gửi mới 12:00 hằng ngày chỉ cảnh báo chưa gửi, start date 08/12/2026. Nghiệm thu tổng thể theo T27.
