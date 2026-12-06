# Đánh giá FE–BE theo 19 nhóm chức năng

Ngày kiểm tra: **06/12/2026**. Phạm vi: backend `feat/backend-integration`, frontend `feat/backlog-ui-review`, giao diện kết nối thật tại `/app`.

**Kết luận:** Đã có API và giao diện kết nối cho luồng chính của cả 19 nhóm chức năng đã chốt. Có thể sử dụng làm hệ thống quản lý dự án Scrum ở phạm vi đồ án. Chưa thể coi là đầy đủ mọi tính năng của Jira hoặc đã nghiệm thu vận hành production. Đặc biệt, ngày thực hiện issue và gợi ý email theo prefix chưa có backend; lần tích hợp này ẩn hai mục đó thay vì hiển thị thành chức năng đã hoạt động.

## Các PR đã tích hợp

| Repo | PR | Nhánh nhận | Merge commit |
|---|---|---|---|
| Backend | [#14](https://github.com/ngothithanhh/jira/pull/14) | `feat/backend-integration` | `ff18e5841d585c2cf110aa4667692cd19bbd1a8b` |
| Frontend | [#1](https://github.com/ngothithanhh/jira_fe/pull/1) | `feat/backlog-ui-review` | `eaf3ffabcac7913843e6d0f9b33b14d5d6e7a91f` |

FE được sửa tương thích tại `5165c09` trước khi merge. Các PR được merge vào đúng nhánh đích của chúng; không chuyển nhánh mặc định `master`/`main` trong đợt này.

## Đối chiếu từng nhóm

“Đã nối” nghĩa là đã có luồng FE gọi BE tương ứng trong mã nguồn; không có nghĩa mọi tổ hợp dữ liệu của nhóm đó đều được test lại bằng trình duyệt trong đợt này.

| # | Nhóm UC | Luồng FE–BE hiện có | Giới hạn cần biết |
|---|---|---|---|
| 1 | Quản lý tài khoản và xác thực | Đăng ký → nhận OTP → xác minh → đăng nhập; JWT/refresh/logout; hồ sơ, đổi mật khẩu và thu hồi phiên | Chưa có quên mật khẩu qua email. Đợt này kiểm SMTP giả lập, chưa xác nhận Gmail thật nhận thư |
| 2 | Quản lý người dùng | Sysadmin xem/lọc/phân trang, khóa/mở khóa và quản lý role hệ thống | Quyền hệ thống dành cho sysadmin; xóa bị chặn khi dữ liệu liên kết không cho phép |
| 3 | Quản lý project | Người dùng tự tạo project, nhận quyền quản lý project; xem/sửa/xóa theo quyền, xử lý trùng key | Project còn dữ liệu có thể trả 409 khi xóa; không tự xóa toàn bộ cây dữ liệu |
| 4 | Quản lý thành viên project | Mời bằng email đầy đủ, chọn role project, xem lời mời, chấp nhận/từ chối, hủy/gửi lại; đổi role/gỡ thành viên | Chưa có gợi ý theo prefix email; người nhận phải chấp nhận trước khi có membership |
| 5 | Quản lý issue | Tạo/xem/sửa, người phụ trách, priority, story points, công việc cha/con, chuyển trạng thái, xóa có version | Chưa lưu ngày bắt đầu/kết thúc issue. Lưu thông tin → phân công → trạng thái là các request riêng, có thể thành công một phần |
| 6 | Quản lý comment và attachment | Comment CRUD và quyền tác giả; upload/list/download/delete file lưu PostgreSQL local | File tối đa 10 MiB; không tự di chuyển attachment legacy từ nhà cung cấp cũ |
| 7 | Quản lý issue type | Sysadmin CRUD danh mục; người có quyền project gán/gỡ và chọn mặc định; dùng khi tạo/lọc issue | Không gỡ loại đang được sử dụng; migration 009 bảo vệ một loại mặc định mỗi project |
| 8 | Quản lý status và workflow | Sysadmin quản lý status/rule; project đọc cấu hình; chuyển trạng thái dùng allowed transitions | Nhóm status cố định, không đổi category của status đang có; chưa có nhiều workflow scheme riêng như Jira |
| 9 | Quản lý role và permission | Quản lý role, ma trận permission; phân biệt sysadmin với role trong membership project | Chỉ sysadmin vượt phạm vi project; các tài khoản khác cần quyền tại project tương ứng |
| 10 | Quản lý Scrum board | Tạo/xem/đổi tên/xóa board, chọn board và sprint; dữ liệu card thật | Sprint CLOSED chỉ xem; không tự chọn board khác khi ID yêu cầu không tồn tại |
| 11 | Quản lý column và mapping status | CRUD cột, WIP, map/unmap status, đổi thứ tự cột và lưu BE | Mapping trùng hoặc cấu hình còn được tham chiếu có thể trả 409 |
| 12 | Quản lý sprint | Tạo/sửa/xóa sprint FUTURE, start, complete và chọn nơi chuyển issue chưa hoàn thành | Một ACTIVE sprint mỗi project; sprint đã bắt đầu/đóng bị giới hạn sửa theo nghiệp vụ |
| 13 | Quản lý sprint backlog | Thêm/gỡ issue, chuyển vào sprint và đổi thứ tự; hoàn thành sprint giữ/chuyển đúng công việc | Không sửa backlog của sprint CLOSED |
| 14 | Quản lý product backlog | Danh sách và thứ tự được lưu, kéo sắp xếp, đưa issue vào sprint, hiển thị cha/con | Sắp xếp gửi đủ scope; chưa có revision riêng cho toàn backlog để báo mọi xung đột reorder |
| 15 | Theo dõi và di chuyển issue trên board | Kéo/menu chuyển cột và sắp thứ tự; chọn status nếu cột map nhiều status; WIP/workflow/version được BE kiểm | Cùng card/version có lượt sau trả 409; chưa đẩy thay đổi realtime tới mọi trình duyệt |
| 16 | Tìm kiếm, lọc và phân trang issue | Keyword, status/type/assignee/reporter/sprint/priority/unassigned; sort và count ở DB | Tối đa 100 bản ghi/trang; không hỗ trợ ngôn ngữ truy vấn JQL |
| 17 | Notification | Chuông thông báo, inbox, số chưa đọc, đánh dấu một/tất cả và xóa theo người nhận | Chưa có WebSocket/SSE. Email hiện dành cho OTP và lời mời, không phải mọi loại notification |
| 18 | Báo cáo Scrum | Summary, biểu đồ burndown theo event và velocity theo snapshot sprint | Lịch sử legacy chưa được ghi nhận trả trạng thái không có dữ liệu; không dựng số liệu giả |
| 19 | Quản trị hệ thống | Tổng quan, quản trị người dùng/role/cấu hình; audit hệ thống và audit riêng project, lọc/phân trang | Chưa phải hệ thống monitoring, cảnh báo, backup/restore và vận hành production đầy đủ |

## Những lỗi tương thích đã xử lý trước merge FE

1. **Issue lưu giả thành công:** BE `UpdateIssueRequest` chỉ nhận `summary`, `description`, `priority`, `storyPoints`. FE không còn gửi assignee/status vào API này. Nút Lưu gọi tuần tự API metadata, `/assign`, `/status`. Mỗi bước xác nhận phần đã lưu; bước lỗi dừng chuỗi, giữ lựa chọn còn lại, không tự replay.
2. **Mất quyền cấu hình issue type:** bỏ phụ thuộc vào `canManageIssueTypes` không có trong response BE; khôi phục gate dựa trên `systemAdmin` hoặc permission project `MANAGE_BOARD`/`UPDATE_PROJECT`, kể cả ngay trước mutation.
3. **Ngày issue không được BE lưu:** ẩn hai ô ngày; BFF từ chối `schedule` thay vì gửi một trường bị bỏ qua.
4. **Gợi ý người nhận gọi endpoint chưa có:** bỏ luồng prefix và endpoint BFF tương ứng; vẫn nhập email đầy đủ và sử dụng lời mời hiện có.

Đã sửa hai điểm chờ sai trong test issue và race khi tháo route đang giữ request ở test board. Không thay đổi nghiệp vụ board để làm test qua.

## Bằng chứng kiểm tra đợt này

| Kiểm tra | Kết quả | Phạm vi và giới hạn |
|---|---|---|
| BE unit | **444 pass** | Maven test; lượt clean verify cũng chạy qua toàn bộ unit trước bước browser lỗi đường dẫn |
| PostgreSQL integration, rerun cuối | **111 pass, 0 fail/error/skip** | Cluster tạm trên cổng 55432; controller/service/security/DB và các tình huống rollback/race của suite |
| OTP Chromium | **Pass**, nằm trong 111 integration | FE build thật, BE thật, SMTP fixture; đăng ký, chưa OTP không đăng nhập, F5/tab cũ/mã sai, đăng nhập sau xác minh, tài khoản legacy |
| FE unit/contract/model | **181 pass** | `connected-*.test.mjs`, `planning-model.test.mjs`, `ui-demo-model.test.mjs` |
| FE production build | **Pass** | Next build và TypeScript; không chỉ chạy development server |
| Issue/backlog Chromium | **18 checks pass** | Có tạo/sửa, lưu metadata+assign+status, gỡ phân công, lỗi bước assign, không replay metadata, backlog/sprint, quyền và đổi phiên |
| Configuration Chromium | **15 checks pass** | CRUD type/status/rule, default project, PM và sysadmin, 409, gate503, mất response, đổi tài khoản, mobile |
| Board Chromium | **13 checks pass** | Sprint/epic filtering, kéo chuột/phím, mapping/WIP, stale version, CLOSED, quyền, đổi phiên và cleanup |
| Migration | **Pass** | DB mới trống chạy 000..015 và chạy lại; QA clone migrate hai lần; giả lập cột legacy để kiểm trigger 015 cấp mặc định và giữ giá trị đã chỉ định, sau đó rollback |
| Review độc lập | **Hoàn tất** | Bốn finding tương thích và các finding test đã đóng; không còn finding chặn merge trong phạm vi review |
| Quét credential trước push | **Pass** | Đối chiếu giá trị local với file/lịch sử định push; không commit application.properties local, mật khẩu, log hoặc build |

Lỗi integration đầu tiên là đường dẫn Playwright bundle cũ không tồn tại; rerun với runtime hiện tại đã qua. Lỗi assert assignee ban đầu là test đọc ngay khi Save vừa bị khóa, trước khi assign/status hoàn tất; test cuối chờ response thật và kiểm lại dữ liệu từ BE.

Các browser suite dùng **bản sao QA mới**, BE 8081/FE 3131 và mail worker tắt. Không migrate hoặc ghi vào DB demo trong đợt này. Lỗi assign503 được giả lập ở trình duyệt để kiểm UI; đây không phải bằng chứng về một sự cố SMTP hoặc lỗi sau commit ở server.

## Nguồn để đối chiếu

- BE: `src/main/java/com/example/jira/controller/`, `security/ProjectSecurity.java`, `dto/account/AccountContext.java`, `dto/issue/UpdateIssueRequest.java`; các package `invitations`, `verification`, `mail` và `service/impl`.
- DB: `scripts/migrations/000_baseline.sql` đến `015_legacy_project_default_status.sql`; runner `scripts/migrate.ps1` kiểm checksum và ghi ledger cùng transaction.
- Test BE: `src/test/java/` và `src/integration-test/java/`; xem thêm `REGRESSION_TESTS.md` và `EMAIL_VERIFICATION_E1.md`.
- [FE kết nối thật](https://github.com/ngothithanhh/jira_fe/tree/feat/backlog-ui-review/src/features/connected): `issues`, `board`, `configuration`, `members`, `invitations`, `account`, `admin-users`, `admin-roles`, `audit`, `notifications`, `reports`, `admin-overview`.
- [Browser/contract tests FE](https://github.com/ngothithanhh/jira_fe/tree/feat/backlog-ui-review/tests). Bằng chứng log và screenshot local nằm trong workspace `outputs/backend-integration/pr-dec06/`; không đưa credential và log cá nhân lên Git.

## Việc còn lại nếu muốn hoàn thiện hơn

Ưu tiên nghiệp vụ tiếp theo: quên mật khẩu qua email; thiết kế/lưu/lọc ngày thực hiện issue nếu cần; chỉ bổ sung gợi ý email sau khi chốt quyền tra cứu và hợp đồng API. Không dùng UI giả làm bằng chứng các mục này đã có.

Trước khi triển khai thật: kiểm thư Gmail vào đúng hộp thư, kiểm cấu hình môi trường đích, backup/restore, giới hạn tài nguyên và tải, giám sát/cảnh báo, cùng CI chạy các bộ test. Chưa kiểm benchmark tải hoặc mọi cách xen kẽ đồng thời; không tuyên bố “không còn bug”.

Các chức năng mở rộng như worklog, release/version, label/component, bulk operation, JQL và realtime nhiều người dùng chưa nằm trong mức hoàn thiện đã xác nhận ở đây; nếu cần phải chốt phạm vi riêng.
