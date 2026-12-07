# Bộ dữ liệu demo VietMart và OpsHub

Kịch bản hư cấu phục vụ thuyết trình, neo lịch vào **07/12/2026** (giờ Việt Nam). Không phải dữ liệu khách hàng hoặc bằng chứng hệ thống từng được dùng trong các ngày lịch sử này. Các project là sản phẩm được đội Scrum quản lý; VietMart không phải website bán hàng được triển khai bởi repo này.

## Dữ liệu và luồng demo

| Thành phần | Nội dung |
|---|---|
| Người dùng | 10 đang hoạt động; admin mặc định vẫn bị khóa |
| SHOP | VietMart – bán lẻ trực tuyến; 52 công việc; 3 sprint đóng, 1 đang chạy, 1 chuẩn bị |
| TEAM | OpsHub – vận hành nội bộ; 24 công việc; 1 sprint đóng, 1 đang chạy, 1 chuẩn bị |
| Công việc | 6 Epic → 22 Story → 32 Task và 16 Bug; liên kết trong cùng project |
| Cộng tác | 156 bình luận theo nội dung công việc; 8 PDF, 4 PNG wireframe, 4 CSV test case |
| Theo dõi | 4 cột/project, workflow, estimate, việc chuyển tiếp giữa sprint, lịch sử và thông báo |
| Lời mời | Mỗi trạng thái ACCEPTED, DECLINED, REVOKED, EXPIRED, PENDING có một fixture |

1. **Minh Anh** (`pm`): mở SHOP → Backlog. Giải thích chuỗi Epic/Story/Task, các việc đã chuyển tiếp, sprint đang chạy và sprint kế tiếp. Task/Epic để 0 điểm; estimate nằm ở Story/Bug nhằm tránh cộng trùng.
2. Mở board **VietMart**: tìm “Xác nhận thanh toán và tạo đơn một lần”, “Theo dõi tiến độ đơn hàng” và các bug liên quan. Có việc cần làm, đang làm, chờ kiểm thử và đã hoàn thành. Cột chờ kiểm thử giới hạn WIP=2; các cột còn lại WIP=0 nghĩa là không giới hạn.
3. Mở chi tiết công việc, xem người phụ trách, cha, mô tả và thảo luận. Tìm Epic “Giỏ hàng và thanh toán” để tải tài liệu yêu cầu; Story giỏ hàng/thanh toán có ảnh wireframe; Bug có CSV ca tái hiện. Đây là tài liệu đọc được, không phải tệp rỗng.
4. **Báo cáo**: SHOP có 3 sprint velocity. Commitment/completed lần lượt **22/21**, **29/26**, **26/21**. TEAM sprint đầu **13/16** vì có bug thêm sau start. Active SHOP tổng 38, còn 36 điểm; TEAM tổng 17, còn 17. Burndown gồm thay đổi phạm vi, estimate và trạng thái thực sự sinh qua service.
5. Đăng nhập **Quốc Bảo** (`outsider`): chỉ thấy TEAM, không truy cập SHOP hoặc quản trị hệ thống. Có lời mời SHOP đang chờ; chấp nhận sẽ thêm membership thật và làm thay đổi bộ demo. Lời mời hết hạn ngày **13/12/2026 09:00 +07**; sau đó hệ thống có thể tự cập nhật thành EXPIRED.
6. **Hoàng Nam** (`dev`): thấy cả hai project và thông báo phân công. **Admin** xem tổng quan, role/permission, audit toàn hệ thống; PM xem audit trong project được phép.

Tên/người đăng nhập theo alias: admin = quản trị hệ thống; pm = Nguyễn Minh Anh; dev = Trần Hoàng Nam; tester = Lê Thu Hà; outsider = Phạm Quốc Bảo; sm = Đỗ Gia Khánh; linh = Nguyễn Thùy Linh; huy = Bùi Đức Huy; mai = Vũ Ngọc Mai; dung = Hoàng Tiến Dũng. PM và Scrum Master là vai trò theo project; chỉ SYSTEM_ADMIN được vượt phạm vi project.

Email/mật khẩu/ID tài khoản cũ giữ nguyên; username và tên hiển thị đổi theo nhân vật. Đăng nhập bằng email. Danh sách tài khoản/mật khẩu chỉ lưu trong file private của người vận hành, không đưa vào Git. Email mẫu không nhận thư thật.

## Cách tạo và kiểm chứng

Các script Windows dùng PostgreSQL18 tại `C:/Program Files/PostgreSQL/18/bin`, cluster riêng loopback55433, DB `scrum_demo_v2`, BE Java17 loopback8084. **Không chạy seed vào production**. Chuẩn bị DB staging rỗng qua migration000..015, sao chép identity/role/permission từ backup nguồn; bảo toàn hash, ID, email, enabled, global role; tăng auth_version1 để phiên cũ không hợp lệ sau cutover. Tạo thêm 5 tài khoản có bcrypt và mật khẩu ngẫu nhiên bằng công cụ riêng; không commit file chứa giá trị thật.

Đặt `DEMO_OUTPUT` và `DEMO_PRIVATE_DIR` là thư mục tuyệt đối. Thư mục private có `accounts.local.json` (`accounts`: alias/email/password/name/username), và `source.dump` để đối chiếu. Các script không ghi giá trị nhạy cảm ra log.

1. `generate-files.py OUTPUT`: tạo tài liệu bằng ReportLab/Arial (Python có reportlab). Render bốn HTML wireframe thành PNG bằng Playwright trước upload; render PDF bằng PyMuPDF/Poppler để kiểm tra đủ chữ, dấu và không bị cắt. `attachments.json` là danh sách upload.
2. `node seed.cjs`: API thật tạo catalog/project/board/issue, phân công/estimate, start/transition/complete sprint, comment và upload. User/membership là fixture. Các API mutation chạy tuần tự; mất response thì dừng kiểm tra checkpoint, không tự replay. Chỉ retime bản ghi sinh bởi lượt seed này trong transaction local; snapshot giá trị được giữ từ service, không sửa số liệu báo cáo cho đẹp.
3. `node invitations.cjs`: fixture lời mời trong ứng dụng và audit/notification đúng actor. **Không tạo mail_outbox**; token hash ngẫu nhiên không cung cấp liên kết email đã gửi. Chấp nhận trong hộp lời mời dùng phiên người nhận; không dùng fixture để chứng minh luồng gửi email.
4. `psql ... -f validate.sql`: 32 nhóm SQL kiểm quan hệ, thời gian, trạng thái, snapshot kỳ vọng, actor, WIP và schema. Chỉ tạo bảng tạm rồi rollback; lỗi dừng. `node identity.cjs` đối chiếu hash/ID/quyền với backup riêng và toàn bộ parent/type/project với scenario, chỉ in kết quả.
5. `browser.cjs`: cần Playwright + Chromium, `PLAYWRIGHT_MODULE`, `CHROMIUM_PATH`, `DEMO_ORIGIN=http://127.0.0.1:3134` hoặc HTTPS thật. Mở UI/BFF, kiểm 10 tài khoản, scope, report, download so SHA256. Chỉ đọc nghiệp vụ; đăng nhập sinh phiên. SQL validator là acceptance cho trạng thái seed ban đầu, không phải healthcheck lâu dài sau khi người dùng thao tác hoặc lời mời tự hết hạn.
6. Dừng BE staging trước dump; xóa refresh_tokens của staging. Không chép registration/OTP/outbox/session từ DB nguồn. Xuất `pg_dump -Fc --no-owner --no-privileges` rồi kiểm `pg_restore --list`; archive chứa attachment local trong DB.

## Nhập và chuyển kết nối trên VPS

Đích `/opt/scrum`, Compose `scrum-prod`; PostgreSQL/container/volume đang có được giữ. Không build hoặc mở BE thứ hai trên VPS. Sao lưu DB cũ + env/Compose/site riêng quyền600 trong thư mục700; ghi container/HTTP baseline của ứng dụng khác. Backup chứa dữ liệu nhạy cảm, không đưa Git.

Chuyển archive vào `/opt/scrum/backups/demo-v2.dump`, `validate.sql` và `import.sh` vào `/opt/scrum/demo-v2/`; chuẩn hóa LF. Chạy `bash demo-v2/import.sh` tại `/opt/scrum`: chỉ tạo DB mới `scrum_demo_v2`, restore và grant CRUD cho `scrum_app`. DB đã tồn tại thì dừng, không tự drop/ghi đè. Import hoặc validator lỗi thì backend vẫn dùng DB cũ.

Sau import/đối chiếu identity thành công, cập nhật Compose từ repo với `DB_URL=.../${APP_DB_NAME:-scrum_prod}`. Chỉ cấu hình `APP_DB_NAME=scrum_demo_v2` trong `.env.production`; biến `POSTGRES_DB`, healthcheck PG và script bootstrap/migrate cũ vẫn là `scrum_prod` cho quy trình khởi tạo ban đầu. Không chạy lại bootstrap/migrate hardcode để cập nhật DB demo; archive đã chứa đủ schema/ledger đã kiểm checksum.

Đưa riêng site Scrum về bảo trì trong lúc cutover, `nginx -t` rồi reload. Chạy `docker compose -p scrum-prod --env-file .env.production -f compose.production.yml up -d --no-deps backend`. Chỉ backend được recreate. Chờ validate/startup/health và read API, sau đó phục hồi proxy site Scrum (`proxy_cache off`) và reload Nginx. FE giữ nguyên image. Chạy browser.cjs HTTPS, SQL validator trên DB mới, đối chiếu container ID/restart và HTTP baseline ứng dụng khác.

Rollback: giữ site Scrum bảo trì; đổi `APP_DB_NAME` về giá trị trước cutover (`scrum_prod` ở lần đầu), kiểm Compose, recreate **riêng backend**. Khi backend/API cũ đạt mới mở site lại. Giữ cả DB mới và backup để kiểm tra. Không restore đè `scrum_prod`, không `down -v`, không prune, không restart Docker/PG/mail/HRM/VTeach. Không thêm giới hạn RAM/heap/Node so với cấu hình được chủ sở hữu chốt.

`cutover.sh` tự thực hiện bảo trì/chuyển/API nội bộ/mở site; cần các bản backup `before.env`, `before.compose.yml`, `before.nginx.conf`, cấu hình `compose.next.yml`, `internal.cjs` và credential seed riêng có sẵn tại `tools/credentials.local.json`. Script chỉ phục vụ lần chuyển từ `scrum_prod` sang v2; không tự chạy lại trên môi trường đã chuyển. Rollback kiểm thành công restore, recreate, healthy và DB_URL cũ trước khi mở site. Credential chỉ truyền qua stdin tới Node trong container FE, không in ra log.

## Kết quả triển khai ngày 07/12/2026

- HTTPS [scrum.vteach.site/app](https://scrum.vteach.site/app) dùng `scrum_demo_v2`; giữ nguyên image FE/BE, chỉ đổi kết nối backend.
- Local và VPS đạt 32 nhóm SQL acceptance; source identity/hash/global roles được so sánh không xuất secret; đủ 16 migration. DB cũ giữ nguyên 6 users/2 projects/17 issues, có backup trước chuyển.
- Browser local và HTTPS đều đạt: 10 lần đăng nhập đúng quyền; board/backlog, 6 baseline sprint, burndown/velocity; 16 file SHA256 đúng nội dung; chi tiết và thảo luận, audit và quản trị. Không phát hiện pageerror. Không chạy gửi mail thật trong lượt seed/kiểm tra này.
- Snapshot mới: 11 users (10 enabled), 76 issues, 8 sprints, 156 comments, 16 attachments, 572 audit entries, 373 notifications trước thao tác demo.
- 18 container ứng dụng khác và FE/PG Scrum giữ ID; không tăng restart/OOM. HTTP bốn domain khác giữ baseline 302/302/200/200.
- Review độc lập đã đóng các lỗi timeline, actor invitation và nhánh rollback. Các kiểm tra trên không phải kiểm thử tải/chạy đồng thời; không kích hoạt lỗi production để thử rollback. Bộ seed không thay thế regression test của ứng dụng.
