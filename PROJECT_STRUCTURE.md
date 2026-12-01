# Cấu trúc thư mục và mã nguồn đề xuất

Cây dưới đây dành cho giai đoạn triển khai sau phê duyệt. Đây là cách bố trí trong một thư mục dự án để giữ hợp đồng và kiểm thử liên service gần nhau, với các tiến trình độc lập theo TK §3.1. Tên package gốc, công cụ build, phiên bản thư viện và cú pháp tệp migration được chốt tại T01/T02 theo D10.

```text
<project-root>/
├── AGENTS.md
├── IMPLEMENTATION_PLAN.md
├── TASK_CHECKLIST.md
├── DEPENDENCY_MAP.md
├── PROJECT_STRUCTURE.md
├── IMPLEMENTATION_RISKS.md
├── web/
│   └── src/
│       ├── app/                         # Khung ứng dụng, điều hướng và phiên
│       ├── api/                         # Client gọi Gateway, ánh xạ lỗi REST
│       ├── components/                  # Bảng, trạng thái, biểu mẫu dùng chung
│       └── features/
│           ├── auth/
│           ├── accounts/
│           ├── projects/
│           ├── imports/
│           ├── schedules/
│           ├── progress/
│           ├── statistics/
│           └── notifications-reports/
├── gateway/
│   └── src/
│       ├── main/java/<basePackage>/gateway/
│       │   ├── routing/
│       │   ├── security/
│       │   └── observability/
│       ├── main/resources/
│       └── test/
├── services/
│   ├── auth-service/
│   │   └── src/
│   │       ├── main/java/<basePackage>/auth/
│   │       │   ├── account/
│   │       │   ├── session/
│   │       │   ├── audit/
│   │       │   └── security/
│   │       ├── main/resources/db/migration/
│   │       └── test/
│   ├── project-service/
│   │   └── src/
│   │       ├── main/java/<basePackage>/project/
│   │       │   ├── project/
│   │       │   ├── membership/
│   │       │   ├── citizen/
│   │       │   ├── parcel/
│   │       │   ├── assignment/
│   │       │   ├── importcommit/
│   │       │   ├── schedule/
│   │       │   ├── result/
│   │       │   ├── progress/
│   │       │   ├── statistics/
│   │       │   └── integration/
│   │       ├── main/resources/db/migration/
│   │       └── test/
│   └── document-report-service/
│       └── src/
│           ├── main/java/<basePackage>/drs/
│           │   ├── document/
│           │   ├── importbatch/
│           │   ├── extraction/
│           │   ├── job/
│           │   ├── report/
│           │   ├── notification/
│           │   ├── filestore/
│           │   └── integration/
│           ├── main/resources/db/migration/
│           └── test/
├── contracts/
│   ├── public/                          # OpenAPI /api/v1 theo chủ sở hữu
│   └── internal/                        # OpenAPI /internal/v1 theo chủ sở hữu
├── tests/
│   ├── integration/                     # Luồng nhiều tiến trình
│   ├── e2e/                             # Kịch bản ba vai trò qua Gateway
│   └── fixtures/                        # Dữ liệu giả lập/được phép
├── ops/
│   ├── local/                           # Cấu hình mẫu và hướng dẫn chạy local
│   └── runbooks/                        # Sao lưu, phục hồi, retry và đối soát
└── docs/
    ├── decisions/                       # Quyết định Q/D có tham chiếu phê duyệt
    └── acceptance/                      # Truy vết kiểm thử và UAT
```

Trong mỗi nhóm nghiệp vụ backend, tổ chức controller, service và repository theo trách nhiệm thực tế. DTO đặt cùng biên API, giao dịch do service điều phối và truy vấn do repository quản lý. React dùng lại phần tử trình bày nhưng lấy quyền, tiến độ và trạng thái nghiệp vụ từ API. Chỉ tạo các thư mục khi task tương ứng cần tới.

| Chủ sở hữu | Dữ liệu và mã chịu trách nhiệm |
| --- | --- |
| Auth | `account`, `auth_session`, `account_audit`. Tách quyền, thu hồi phiên và audit. Đọc phần việc của Project qua API nội bộ khi luồng được duyệt. |
| Project | `project`, `membership`, `citizen`, `project_citizen`, `parcel`, `assignment`, `schedule`, `step_window`, `step_result`, `result_history`, `project_audit`, `import_receipt`. Chịu trách nhiệm validate/commit và cung cấp chỉ số/snapshot. |
| DRS | `import_batch`, `import_row`, `job`, `weekly_report`, `notification`, và kho tệp riêng tư. POI thuộc extraction. Adapter AI chỉ bổ sung khi Q13 được duyệt. |
| Gateway | Định tuyến, xác thực token ở biên, giới hạn lưu lượng và request ID. Route upload thuộc DRS theo D08. |
| React | Hiển thị theo vai trò, gọi duy nhất Gateway. Các route và nút UI theo quyền đã duyệt. |

Mỗi service sở hữu migration và thông tin kết nối riêng với một instance PostgreSQL local. ID liên service là tham chiếu logic. Các đường ghi và đọc liên service đi qua REST nội bộ với quyền caller. Tệp người dân và thông tin xác thực môi trường lưu ngoài mã nguồn. T01 duy trì hợp đồng dùng chung ở mức API, tránh chia sẻ entity/repository giữa các service.
