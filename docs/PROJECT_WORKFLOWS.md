# Workflow theo dự án

`workflow_rules` là mẫu cho dự án mới. `project_workflow_rules` là nguồn kiểm tra chuyển trạng thái issue/board. Tập quy tắc rỗng không fallback về mẫu.

## Dữ liệu và quyền

Migration017 sao chép mẫu hiện tại vào mọi project có sẵn. Bảng mới có unique `(project_id, from_status_id, to_status_id)`, cấm nguồn trùng đích, FK status và `ON DELETE CASCADE` cho project. Không đổi issue, lịch sử, mapping board hoặc báo cáo. Status/issue type vẫn là danh mục chung; nhóm status giữ cố định.

`MANAGE_WORKFLOW` cấp mặc định cho PROJECT_MANAGER một lần trong migration và khi tạo role mới. Seeder không phục hồi grant đã thu hồi. Lead/System Admin dùng chính sách project hiện có; member cần VIEW_PROJECT để đọc, MANAGE_WORKFLOW để ghi. MANAGE_BOARD không tự cấp quyền workflow.

## Hợp đồng

| Method | Endpoint sau /api | Kết quả/quyền |
| --- | --- | --- |
| GET | projects/{projectId}/workflows/rules | VIEW_PROJECT, danh sách có projectId |
| POST | projects/{projectId}/workflows/rules | MANAGE_WORKFLOW, body fromStatusId/toStatusId;201 |
| DELETE | projects/{projectId}/workflows/rules/{ruleId} | MANAGE_WORKFLOW;204 |
| GET | projects/{projectId}/workflows/allowed-transitions?currentStatusId=... | VIEW_PROJECT; các status đích |
| GET | workflows/allowed-transitions?projectId=...&currentStatusId=... | Legacy, bắt buộc project rõ ràng |

ID project là projects trên path; ruleId thuộc project_workflow_rules; status ID thuộc issue_statuses. DELETE tìm cả project/rule. Lỗi:400 dữ liệu/ID thiếu hoặc nguồn trùng đích,401 chưa xác thực,403 thiếu quyền,404 không có project/rule/status sau kiểm quyền,409 cạnh đã tồn tại. Dùng ApiError hiện có.

`/workflows/rules` giữ CRUD mẫu do System Admin quản lý, thay mẫu không tác động project cũ. Tạo project sao chép mẫu bằng một INSERT SELECT trong cùng transaction với project và membership.

## Transaction, audit và FE

Thêm/xóa cạnh khóa hàng project và kiểm lại membership/quyền sau khi chờ. Rule và audit cùng transaction, lỗi rollback toàn bộ. Chuyển issue khóa project thật của issue và kiểm cạnh scoped trước WIP/status/lịch sử/notification/report. Board dùng lại IssueService. Xóa cạnh không chuyển issue hoặc xóa lịch sử.

Audit ADD_WORKFLOW_RULE/DELETE_WORKFLOW_RULE dùng entity PROJECT, projectId đúng và mô tả rule ID/cặp status ID. Nhật ký project/admin đọc chung log scoped.

FE cache theo actor/project. Mutation làm stale rules/transitions/issue/board của project; BE quyết định cuối khi tab khác có cache cũ. Không replay mutation khi kết quả chưa rõ. Lỗi ở form/hộp thoại, không thêm toast. Project có màn sửa riêng; màn admin ghi rõ mẫu dành cho project mới.

## Kiểm tra và triển khai

OpenAPI: `postman/specs/project-workflows.openapi.json`. Collection sinh từ spec: `postman/collections/project-workflows`. Collection QA có assertion: `project-workflows-qa`, chỉ dùng loopback/fixture riêng; credential ở environment local, không lên Git.

Trước mỗi lượt collection QA, chạy `node scripts/prepare-workflow-qa.cjs` với `WORKFLOW_QA_ACCOUNTS` trỏ file local có accounts alias pm/outsider/dev/admin và `WORKFLOW_QA_OUTPUT` là thư mục tuyệt đối ngoài repo. Script tạo hai project kiểm thử mới và environment tại `<output>/private/qa.env.json`. Chạy `postman collection run postman/collections/project-workflows-qa -e <output>/private/qa.env.json --reporters cli`. Không chạy lại collection trên fixture đã hoàn tất vì issue/rule đã đổi trạng thái. Fixture chỉ dùng BE loopback8086 với mail tắt.

Unit/regression, PostgreSQL integration và HTTP smoke kiểm A/B, PM/member/outsider, tạo trùng, thu hồi quyền, audit rollback, migration, no fallback và xóa cạnh trong lúc kéo board. Browser kiểm thêm/xóa/hủy, bấm đôi, reload, lỗi đọc, developer chỉ xem và màn nhỏ. Production chỉ đọc/mở hộp rồi Hủy, không tự thay quy tắc demo.

Giữ tag `before-project-workflows-20261207` ở cả BE/FE, backup đúng DB runtime bằng pg_dump, image/config và ledger/checksum. Bảo trì riêng Scrum, dừng BE trước backup/migrate017 rồi triển khai BE/FE tương thích. Giữ nguyên DB/mail config và các app khác; HRM tiếp tục tắt.

Trước mở site và chưa có ghi mới, có thể quay lại image cũ vì mẫu/issue chưa đổi; giữ bảng mới để điều tra. Sau khi người dùng sửa workflow riêng, không tự quay về BE cũ (BE cũ áp mẫu toàn cục). Phải đối chiếu và backup dữ liệu mới trước quyết định phục hồi DB; không tự down migration.
