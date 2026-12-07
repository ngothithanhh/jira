# Tạo công việc với phân công và sprint tùy chọn

`POST /api/issues` giữ các trường cũ và nhận thêm `assigneeId`, `sprintId` (ID DB nguyên dương hoặc null/bỏ trống). Mặc định chưa phân công và product backlog. FE chọn sẵn Task từ danh mục chung, gửi `issueTypeId` thực tế. Không có migration mới.

## Quyền và kiểm tra

- Luôn cần CREATE_ISSUE trong projectId.
- Có assigneeId: cần thêm EDIT_ISSUE như luồng phân công hiện tại. Người nhận phải là thành viên của project, tài khoản enabled.
- Có sprintId: cần thêm MANAGE_SPRINT. Sprint phải thuộc project và đang FUTURE/ACTIVE.
- Kiểm quyền trước khóa project, làm mới project/membership rồi kiểm lại toàn bộ quyền sau khi chờ khóa.
- ID tùy chọn không dương trả400; người nhận ngoài project/disabled hoặc sprint khác project trả400; sprint không tồn tại404; sprint CLOSED/trạng thái thiếu trả409. Thiếu quyền403.
- Kiểm type/cha/trạng thái TO_DO/WIP và cấp mã issue dùng lại luồng cũ. Không nhận reporter/quyền từ body.

## Transaction và lỗi

Khóa projects trước rồi khóa users của người nhận để việc gỡ membership hoặc khóa người nhận không chen giữa kiểm tra và commit. Flush issue để có ID; notification giao việc và audit CREATE_ISSUE/ASSIGN_ISSUE cùng transaction. Nếu có sprint, dùng lại SprintService.addIssueToSprint với propagation REQUIRED: tạo sprint_issues, giữ rank, audit và snapshot ACTIVE. Lỗi bất kỳ bước nào rollback issue, counter project, liên kết, notification, audit và số liệu.

Không gửi email bên ngoài trong transaction này; notification là thông báo trong ứng dụng.

Client khóa bấm đôi và không tự retry mutation. Mất phản hồi hoặc đã nhận issue nhưng completion lỗi: giữ form, khóa Tạo và yêu cầu tải lại kiểm tra. Không có idempotency key cho POST; không bảo đảm đúng một lần khi người dùng tự mở form/gửi request mới.

## Kiểm tra lại

Spec: postman/specs/create-issue-assignment.openapi.json; collection: postman/collections/create-issue-assignment.

scripts/prepare-create-issue-qa.cjs chỉ dùng API loopback8086 và DB QA scrum_move_qa tại55433. Tạo project/role/member/sprint/board mới, xuất credential fixture ngoài Git và collection create-issue-assignment-qa. Không trỏ script lên production. Chạy collection với environment local riêng và reporter CLI.

Unit kiểm quyền/ID/cross-project/disabled; PostgreSQL kiểm commit và rollback khi notification hoặc insert liên kết sprint lỗi. Quyền HTTP kiểm riêng qua collection thật; ProjectSecurity trong PostgresRegressionIT là mock.

## Phát hành

BE trước FE hoặc cùng cửa sổ bảo trì riêng Scrum. Giữ backup image/tag/config; không đổi DB/mail hay chạy migration. FE cũ vẫn tạo theo request cũ; FE mới cần BE mới để lưu assignee/sprint. Nếu rollback, đưa FE về trước rồi giữ BE tương thích; không restore đè dữ liệu vừa tạo.
