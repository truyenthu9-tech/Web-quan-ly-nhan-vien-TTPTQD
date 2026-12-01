# Quan hệ phụ thuộc triển khai

Các mũi tên đi từ task tiền nhiệm đến task sử dụng đầu ra. Bảng chỉ liệt kê phụ thuộc trực tiếp. Các điều kiện Q/D là điều kiện chốt nghiệp vụ hoặc hợp đồng, xem [IMPLEMENTATION_PLAN.md](IMPLEMENTATION_PLAN.md). Số phase dùng để nhóm đầu ra. Có thể làm song song giữa các phase khi đủ tiền nhiệm và điều kiện bổ sung.

```mermaid
flowchart TD
    T00["T00 Duyệt kế hoạch và ghi quyết định"]
    T01["T01 Chốt hợp đồng và kịch bản nghiệm thu"]
    T02["T02 Khởi tạo bốn tiến trình backend, React và PostgreSQL local"]
    T03["T03 Gateway, hợp đồng REST và quan sát"]
    T04["T04 Phiên và xác thực liên service"]
    T05["T05 Đăng nhập và khung giao diện theo vai trò"]
    T06["T06 Quản lý tài khoản theo quyền Giám đốc"]
    T07["T07 Cấp tài khoản và phạm vi Admin"]
    T08["T08 Dự án và membership"]
    T09["T09 Dự án của tôi, tạo/tham gia và Giám đốc xem nhân viên"]
    T10["T10 Người dân, thửa, trách nhiệm và nguồn"]
    T11["T11 Vô hiệu hóa và kiểm tra phần việc"]
    T12["T12 Job bền vững dùng chung cho DRS"]
    T13["T13 Upload riêng tư và trích xuất POI"]
    T14["T14 Validate và commit dữ liệu nhập"]
    T15["T15 Xem, hiệu chỉnh và xác nhận bản nháp"]
    T16["T16 Tích hợp AI có điều kiện"]
    T17["T17 Lịch nháp, gửi và phê duyệt"]
    T18["T18 Biểu mẫu lịch và danh sách chờ duyệt"]
    T19["T19 Kết quả theo bước và lịch sử"]
    T20["T20 Danh sách bước, người dân, thửa và chỉ số gốc"]
    T21["T21 Theo dõi và cập nhật vận động đầu cuối"]
    T22["T22 Tiến độ tổng, thống kê và xếp hạng"]
    T23["T23 Cảnh báo quá hạn"]
    T24["T24 Snapshot và báo cáo thứ Năm"]
    T25["T25 Xem thông báo và báo cáo"]
    T26["T26 Kiểm thử tích hợp và đánh giá vận hành"]
    T27["T27 UAT và quyết định bàn giao"]
    T00 --> T01
    T00 --> T02
    T01 --> T02
    T02 --> T03
    T03 --> T04
    T04 --> T05
    T04 --> T06
    T05 --> T06
    T04 --> T07
    T05 --> T07
    T04 --> T08
    T05 --> T09
    T06 --> T09
    T08 --> T09
    T08 --> T10
    T06 --> T11
    T10 --> T11
    T02 --> T12
    T03 --> T12
    T08 --> T13
    T12 --> T13
    T10 --> T14
    T05 --> T15
    T13 --> T15
    T14 --> T15
    T13 --> T16
    T15 --> T16
    T08 --> T17
    T05 --> T18
    T09 --> T18
    T17 --> T18
    T10 --> T19
    T17 --> T19
    T19 --> T20
    T09 --> T21
    T15 --> T21
    T18 --> T21
    T20 --> T21
    T20 --> T22
    T21 --> T22
    T12 --> T23
    T20 --> T23
    T12 --> T24
    T22 --> T24
    T23 --> T24
    T05 --> T25
    T23 --> T25
    T24 --> T25
    T07 --> T26
    T11 --> T26
    T16 --> T26
    T21 --> T26
    T22 --> T26
    T25 --> T26
    T26 --> T27
```

| Task | Tiền nhiệm trực tiếp | Điều kiện bổ sung |
| --- | --- | --- |
| T00 | — | Phê duyệt của chủ dự án |
| T01 | T00 | G0, D01–D03, D06–D09 theo lát cắt |
| T02 | T00, T01 | D10 phần môi trường |
| T03 | T02 | D08 |
| T04 | T03 | D01, D10 phần bảo mật |
| T05 | T04 | — |
| T06 | T04, T05 | D01 phần hồ sơ/cấp mật khẩu |
| T07 | T04, T05 | Q12 |
| T08 | T04 | Q02, D02 |
| T09 | T05, T06, T08 | D06 phần danh sách |
| T10 | T08 | Q05, Q14 phần vòng đời/phạm vi, D03 |
| T11 | T06, T10 | Q12, Q14, D01 phần vô hiệu |
| T12 | T02, T03 | D09 phần job |
| T13 | T08, T12 | Q13 phần bộ mẫu, D04 |
| T14 | T10 | Q05, Q14 phần xử lý ngoại lệ, D03, D05 |
| T15 | T05, T13, T14 | D05 |
| T16 | T13, T15 | Q13 |
| T17 | T08 | Q03, Q04, D06 phần thời gian/lịch |
| T18 | T05, T09, T17 | Q01, D06 phần đọc lịch |
| T19 | T10, T17 | D06 phần thời gian |
| T20 | T19 | D06 phần hợp đồng đọc, Q09 phần màu đã duyệt |
| T21 | T09, T15, T18, T20 | Q01 |
| T22 | T20, T21 | Q06–Q08, Q14 phần lịch sử, D07 |
| T23 | T12, T20 | Q09, Q11 phần kênh, D09 |
| T24 | T12, T22, T23 | Q10–Q11, D07, D09 |
| T25 | T05, T23, T24 | Q11, D09 phần quyền đọc |
| T26 | T07, T11, T16, T21, T22, T25 | D10 |
| T27 | T26 | D10 và toàn bộ quyết định thuộc bản bàn giao |

## Thứ tự tích hợp và nhánh làm song song

1. T00 → T01 → T02 → T03. Chốt trước lát cắt đủ điều kiện, sau đó dựng nền tảng cho tất cả service. T04 và T12 có thể bắt đầu song song khi hợp đồng tương ứng đã rõ.
2. Sau T04, chạy song song T05 và T08. T06/T07 theo T05. T09 cần T06 và T08 để tích hợp danh sách nhân viên và dự án.
3. Từ T08, tách nhánh cấu trúc Project T10 → T14, nhánh upload T13 khi T12 sẵn sàng và nhánh lịch T17 khi Q03/Q04 đã chốt. T13 và T14 hội tụ tại T15. T16 theo Q13 và không nằm trên đường tích hợp bắt buộc của luồng POI.
4. T18 tích hợp UI lịch sau T09/T17. T10 và T17 hội tụ tại T19 → T20. T21 là lần tích hợp đầu cuối giữa nhập dữ liệu, duyệt lịch và cập nhật kết quả.
5. T22 cần dữ liệu tiến độ và kiểm thử đầu cuối. T23 có thể chạy song song khi T12/T20 và chỉ tiêu đã sẵn sàng. T24 gom đầu ra chỉ số và quá hạn. T25 nối báo cáo, thông báo và React.
6. T26 gom các nhánh gồm Admin, xử lý vòng đời tài khoản, quyết định AI, vận động, thống kê và báo cáo. T27 là mốc quyết định bàn giao. T11 đi qua Project để đọc phần việc. Auth xác thực độc lập trước nên giao tiếp hai chiều không tạo vòng phụ thuộc task.

## Chuỗi ảnh hưởng đến mốc bàn giao

Theo số cạnh, một chuỗi dài nhất của đồ thị là T00 → T01 → T02 → T03 → T04 → T08 → T10 → T14 → T15 → T21 → T22 → T24 → T25 → T26 → T27. Đây là chuỗi theo quan hệ tiền nhiệm. Đường găng theo thời gian cần ước lượng, nguồn lực và ngày xác nhận các Q/D. Q02, Q03–Q05, Q06–Q11 và quyết định về phạm vi lịch sử có thể giữ các mốc tích hợp tương ứng dù các nhánh khác đã sẵn sàng.

Khi một phương án được duyệt tắt hoặc loại khỏi bản bàn giao, cập nhật hồ sơ quyết định, tiêu chí task và đồ thị trước khi đánh dấu nhánh hoàn tất. T16 có tiêu chí riêng cho quyết định dùng POI-only.
