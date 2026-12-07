# Danh mục loại công việc, status và workflow

## API

| Method | Endpoint (sau /api) | Dữ liệu | Quyền |
| --- | --- | --- | --- |
| GET | issue-types / issue-statuses / workflows/rules | Danh mục thật | Đã xác thực |
| POST | issue-types | typeName | SYSTEM_ADMIN |
| PUT | issue-types/{id} | typeName | SYSTEM_ADMIN |
| DELETE | issue-types/{id} | Không body | SYSTEM_ADMIN |
| POST | issue-statuses | statusName,statusCategory | SYSTEM_ADMIN |
| PUT | issue-statuses/{id} | statusName,statusCategory hiện tại | SYSTEM_ADMIN |
| DELETE | issue-statuses/{id} | Không body | SYSTEM_ADMIN |
| POST | workflows/rules | fromStatusId,toStatusId | SYSTEM_ADMIN |
| DELETE | workflows/rules/{id} | Không body | SYSTEM_ADMIN |
| GET | projects/{projectId}/workflows/rules | Rule riêng của project | VIEW_PROJECT |
| POST | projects/{projectId}/workflows/rules | fromStatusId,toStatusId | MANAGE_WORKFLOW |
| DELETE | projects/{projectId}/workflows/rules/{ruleId} | Không body | MANAGE_WORKFLOW |
| GET | projects/{projectId}/workflows/allowed-transitions?currentStatusId=... | Các status đích của project | VIEW_PROJECT |
| GET | workflows/allowed-transitions?projectId=...&currentStatusId=... | Legacy có scope bắt buộc | VIEW_PROJECT |
| GET | projects/{projectId}/issue-types | Toàn bộ danh mục chung; chỉ Task có default=true | VIEW_PROJECT |
| POST | projects/{projectId}/issue-types/{typeId}?isDefault=true | Đã ngừng, trả410 sau kiểm quyền | MANAGE_BOARD hoặc UPDATE_PROJECT |
| PUT | projects/{projectId}/issue-types/{typeId}/default | Đã ngừng, trả410 sau kiểm quyền | Như trên |
| DELETE | projects/{projectId}/issue-types/{typeId} | Đã ngừng, trả410 sau kiểm quyền | Như trên |

Tên trim 1–50 ký tự. ID là khóa DB nguyên dương. Nguồn và đích workflow phải khác nhau. StatusCategory chỉ TO_DO,IN_PROGRESS,DONE; sau khi tạo nhóm cố định, PUT khác nhóm trả409.

400: body không hợp lệ. 401: thiếu/hết phiên. 403: thiếu quyền. 404: bản ghi không tồn tại. 410: cấu hình gán/gỡ/mặc định theo project đã ngừng. 409: tên/cạnh trùng, nhóm khác nhóm ban đầu, loại mặc định/đang dùng hoặc cấu hình còn tham chiếu.

Không tự gỡ mapping/rule/lịch sử để xóa status. Không đổi loại issue cũ khi chuyển sang danh mục chung. Task là mặc định cố định; không được đổi tên/xóa hoặc tạo biến thể tên Task. Thêm/xóa rule không đổi issue hiện tại.

## Transaction và chạy đồng thời

Workflow hiện tách theo project; `/workflows/rules` chỉ là mẫu cho project mới. Migration017 sao chép mẫu cho project cũ và thêm MANAGE_WORKFLOW cho PM một lần. Đọc [chi tiết workflow dự án](PROJECT_WORKFLOWS.md) về API, khóa project, audit, backup và giới hạn rollback. Project rỗng quy tắc không fallback về mẫu.

Mọi project dùng toàn bộ `issue_types`, không cần gán trước khi tạo issue. `project_issue_types` giữ lại để khôi phục dữ liệu cũ, nhưng không còn whitelist hoặc mặc định riêng. Chỉ Task được trả `default=true`; FE vẫn gửi ID loại người dùng chọn khi tạo issue. Khởi động dùng INSERT có ON CONFLICT để bổ sung Task khi thiếu, giữ ID hiện có và dừng nếu có nhiều biến thể Task. Không cần migration mới.

System Admin xóa loại khác Task: kiểm issue đang dùng, bulk delete liên kết legacy rồi xóa catalog trong cùng transaction. Nếu FK chặn vì tạo issue đồng thời, rollback cả hai bước và trả409; không tự retry. Cờ mặc định legacy không chặn xóa loại chưa dùng. Tên Task được bảo vệ ở BE và các nút sửa/xóa được khóa ở FE. API gán/gỡ/default cũ kiểm quyền quản lý project rồi trả410, không ghi DB.

## Migration và kiểm thử

009_configuration_integrity.sql bổ sung unique partial index tối đa một is_default=true mỗi project và unique cạnh from_status_id/to_status_id. Dữ liệu legacy trùng làm migration dừng trước thay đổi; không tự sửa/xóa bản ghi. Dùng scripts/migrate.ps1 -Database <db> sau backup; ledger/checksum giữ migration cũ bất biến.

scripts/test-postgres.ps1 -WithUnit tạo cluster mới cổng55432 và xác minh đích trước Hibernate create-drop. Test kiểm khởi tạo Task lặp, danh mục chung bỏ qua mặc định legacy, API cũ trả410 khi chạy đồng thời, dọn liên kết và rollback khi xóa catalog lỗi. API/browser local kiểm quyền thật; ProjectSecurity ở DataJpaTest là mock nên không dùng kết quả đó để khẳng định phân quyền HTTP.
