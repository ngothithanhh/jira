# Deploy riêng tại scrum.vteach.site

VPS `163.61.73.78`; thư mục `/opt/scrum`; Compose project **scrum-prod**. Không chạy Compose trong thư mục ứng dụng khác. Không restart Docker, PostgreSQL hệ thống, HRM, VTeach hoặc mail; không dùng prune hay xóa volume khi rollback.

## Bản phát hành

Avatar: phát hành BE và FE cùng migration `016_user_avatars.sql`; xem [luồng, hợp đồng và kiểm thử](../docs/USER_AVATARS.md). Chỉ thêm bảng ảnh, giữ dữ liệu issue và cấu hình mail hiện tại. Với DB runtime `scrum_demo_v2`, chạy migration vào đúng DB đó và cấp quyền cho runtime role; không dùng guard `scrum_prod` của script bootstrap lần đầu.

API avatar trả 503 khi lỗi truy cập DB hoặc mở/commit transaction, giữ phiên đăng nhập; client tải lại snapshot trước khi ghi tiếp. Các lỗi dữ liệu và xung đột version vẫn giữ mã400/409.

Picker tìm kiếm cần phát hành BE có lookup trước FE mới; xem [hợp đồng và kiểm thử](../docs/PICKER_LOOKUPS.md). Không có migration mới. Giữ `APP_DB_NAME=scrum_demo_v2` và mọi secret/cấu hình mail hiện tại khi đổi image; không nạp lại seed demo.

GitHub Actions build hai image Linux trên runner, không build trên VPS. Artifact gồm manifest SHA của hai repo, archive image và checksum. Bản đầu `9f5d01479e0b` chứa BE `9f5d014` + FE `5201a0a`; lưu archive nguyên gốc. Các bản tiếp theo có tag gồm SHA backend, run ID và attempt, tránh ghi đè một tag khi FE thay đổi.

Artifact phải chứa `compose.production.yml`, `bootstrap-db.sh`, `migrate.sh`, `preflight.sh`, `seed-demo.cjs`, Nginx config và thư mục `migrations` chứa 000..015. Bản đầu được chuyển các file này qua SCP riêng trước khi chạy; không mặc định image archive đã chứa migration.

## Cấu hình và thứ tự chạy lần đầu

1. Tạo `/opt/scrum` quyền 700. Kiểm cổng 13130 và tên site chưa được app khác dùng; ghi HTTP/container baseline. Chạy `preflight.sh` và `docker compose ... config --quiet`, không in toàn bộ cấu hình đã nội suy secret.
2. Tạo `.env.production` quyền 600 theo `production.env.example`. DB, JWT, mã hóa outbox và HMAC OTP dùng khóa mới. Chỉ chuyển secret qua SSH; không commit và không chép env vào image.
3. Xác minh checksum, `docker load` archive. Khởi động **riêng postgres** bằng `docker compose -p scrum-prod --env-file .env.production -f compose.production.yml up -d postgres`; chờ healthy.
4. Chạy `bash bootstrap-db.sh` **trước** `bash migrate.sh`: script đầu tạo `scrum_app` với mật khẩu đã cấu hình. Migration kiểm đúng DB/user, checksum, advisory lock, commit schema và ledger cùng transaction. Chạy lại migrate để kiểm idempotence. Lỗi thì dừng trước BE.
5. Trên DB mới, nạp fixture user ban đầu trong transaction: 5 tài khoản mẫu với bcrypt/mật khẩu ngẫu nhiên; thêm bản ghi `admin@jira.com` bị khóa từ đầu. Yêu cầu bảng users rỗng; không reset hoặc nạp đè DB đã có dữ liệu.
6. Khởi động BE private, `ddl-auto=validate`. Seeder tạo role/permission nhưng không tạo lại admin mặc định vì email đó đã tồn tại. Sau khi BE sẵn sàng, gán role SYSTEM_ADMIN cho tài khoản admin mới bằng ID tra từ tên role/email; không gán SYSTEM_ADMIN cho thành viên project. Kiểm đăng nhập admin mới thành công và admin mặc định bị từ chối trước khi mở public.
7. Khởi động FE, vẫn chưa proxy public vào app. Chạy seed bằng Node image đã build, network `scrum-prod_default`; mount thư mục seed riêng vào `/seed`. `credentials.local.json` phải chứa `password` và danh sách `users` có các userName admin/pm/dev/tester/outsider. Chạy `node seed-demo.cjs prepare`: ghi checkpoint mỗi API đã xác nhận và tạo SQL membership fixture.
8. Nạp `seed-members.sql` vào đúng DB mới, rồi chạy `node seed-demo.cjs finish`. Catalog/project/issue/sprint/board/comment dùng API thật; user và membership là fixture khởi tạo, không phải bằng chứng OTP hoặc chấp nhận lời mời. Sprint đóng sinh snapshot qua start/chuyển trạng thái/complete thật. Nếu lỗi ở một API, dừng để đối chiếu DB/checkpoint; không tự replay mutation mất response.
9. Cấu hình Gmail SMTP local, bật `MAIL_ENABLED=true` sau khi seed xong. Kiểm thư chỉ tới email chủ sở hữu; không gửi tới địa chỉ mẫu `example.test`.
10. Thêm A record **scrum** tới IP VPS; tạo site Nginx riêng. Cấp SSL bằng ACME webroot `/var/lib/scrum-acme` (khác thư mục secret quyền 700). Kiểm `nginx -t` rồi reload, không restart. Chỉ chuyển site từ bảo trì sang proxy app sau kiểm tra nội bộ thành công.

Theo yêu cầu chủ sở hữu, Compose không đặt giới hạn RAM container hoặc heap/Metaspace Java, Node; runtime dùng mặc định. Giới hạn CPU, pool kết nối, thread và xoay vòng log vẫn giữ. VPS ít RAM đã được chủ sở hữu chấp thuận cho demo; quan sát RAM thực tế và baseline sau từng bước. Không tự thêm swap hoặc sửa tài nguyên của app khác.

## Luồng proxy và cấu hình IP

Nginx chuyển toàn bộ request tới `127.0.0.1:13130` → Next BFF → BE private → PostgreSQL private. Không publish BE/DB, không thêm `/api` proxy trực tiếp vào Spring.

`APP_ORIGIN` và `APP_PUBLIC_BASE_URL` đều là `https://scrum.vteach.site`. Next cấp cookie Secure/HttpOnly. Nginx ghi đè XFF bằng `$remote_addr`; BFF chỉ chuyển một IP hợp lệ khi `TRUST_PROXY_HEADERS=true`; Spring nhận forwarded header trên mạng private để giới hạn OTP theo IP. Nếu thêm CDN/proxy trước Nginx, phải thiết kế lại danh sách proxy tin cậy, không tự tin header từ Internet.

aaPanel trên VPS bật proxy cache chung ở `http{}`. Site Scrum phải có `proxy_cache off`, bypass/no-cache riêng để tránh HTML/RSC cũ sau khi thay image và không cache BFF có phiên. Không purge cache chung của các app khác. Cài `scrum.logrotate` riêng cho access/error log Scrum; sau rotate chỉ reopen log Nginx.

## Kiểm thử sau deploy

- HTTPS đúng domain; đăng nhập/refresh/logout, admin bị khóa, project scope, BFF foreign-Origin bị chặn.
- Issue/backlog/board, chuyển trạng thái, comment, tải file localDB, báo cáo và audit; lỗi phiên/version không tự replay.
- Xác minh schema ledger 16 migration và runtime user không phải owner; startup validate thành công.
- OTP thật: phân biệt SMTP accepted với thư thật vào inbox; không tuyên bố người nhận đã nhận nếu chỉ có trạng thái provider accepted.
- HTTP/container baseline của HRM prod/test, VTeach, webmail trước/sau; kiểm OOM/restart, RAM, disk và log.
- Kiểm lịch gia hạn SSL và deploy hook reload Nginx sau `nginx -t` khi chứng chỉ của riêng Scrum được gia hạn.

## Backup và rollback

Bộ demo VietMart/OpsHub và quy trình chuyển sang DB riêng `scrum_demo_v2`: xem [demo-v2/README.md](demo-v2/README.md). `APP_DB_NAME` chỉ chọn DB cho backend, mặc định `scrum_prod`; không đổi DB khởi tạo của PostgreSQL hoặc tự di chuyển dữ liệu.

Trước mỗi lần nâng cấp, lưu manifest/image ID hiện tại, `.env.production` quyền 600 và `pg_dump -Fc` của DB backend đang kết nối (hiện là **scrum_demo_v2**, đối chiếu `DB_URL` trước backup) trong `/opt/scrum/backups`; kiểm archive có thể đọc. Giữ ít nhất bản ngay trước khi nâng cấp. Backup DB chứa cả attachment local và lịch sử; không đưa lên Git.

Nếu BE/FE lỗi mà schema tương thích, sửa hai image tag về bản cũ rồi `up -d backend frontend` trong project scrum-prod. Không chạy song song hai bộ BE khi thiếu RAM. Nếu migration không tương thích, giữ bản backup hiện tại, dừng riêng BE/FE, phục hồi DB Scrum từ bản trước nâng cấp rồi chạy đúng image tương ứng. Không tự chạy down migration hoặc restore sang DB khác.

Nếu triển khai đầu lỗi, giữ DB/log để kiểm tra, cho riêng site Scrum trả bảo trì và dừng container BE/FE của Scrum. Không dùng `down -v`. Chỉ phục hồi file site Scrum từ backup, `nginx -t` rồi reload; các site cũ giữ nguyên.

## Phát hành workflow theo dự án

Workflow theo dự án phát hành theo [hướng dẫn riêng](../docs/PROJECT_WORKFLOWS.md): backup DB runtime, bảo trì riêng Scrum, dừng BE trước migrate017 rồi triển khai BE/FE cùng phiên bản. Kiểm ledger/tập cạnh legacy/quyền PM trước mở site. Không rollback về BE cũ sau khi có sửa rule riêng mà chưa đối chiếu dữ liệu. Không thay DB/mail config hoặc dịch vụ khác.

Kiểm tra ID workflow sai kiểu trả400, không biến thành401 do error dispatch; advice giới hạn cho hai controller workflow.

## Phát hành hộp xác nhận chuyển sprint

Theo [hợp đồng chuyển sprint](../docs/SPRINT_MOVE_CONFIRMATION.md), phát hành BE có endpoint atomic trước FE hoặc cùng cửa sổ bảo trì riêng site Scrum. Không cần migration; giữ DB, mail và các biến môi trường khác. Chỉ đổi hai image BE/FE, kiểm image ID thực chạy, health, private API và trang đăng nhập trước mở proxy. Trên QA riêng đã kiểm rollback, tranh khóa và thu hồi quyền; trên VPS chỉ kiểm đọc/mở hộp rồi Hủy, không chuyển task demo tự động.

## Phát hành danh mục loại công việc chung

Phát hành form tạo có assigneeId/sprintId: BE trước FE hoặc cùng cửa sổ bảo trì riêng Scrum; không cần migration. Xem [luồng tạo công việc](../docs/ISSUE_CREATION.md). Giữ backup image/config, DB/mail và các ứng dụng khác; production chỉ kiểm mở form và Hủy.

Theo [cấu hình danh mục](../docs/CONFIGURATION.md), mọi project dùng danh mục chung và mặc định Task; bỏ UI gán/gỡ/default. Backup DB runtime và image/env/compose trước đổi đồng bộ BE/FE trong bảo trì riêng Scrum. Không cần migration mới; giữ bảng/cờ legacy và loại của issue hiện có. Kiểm có đúng một tên Task (không phân biệt hoa thường/khoảng trắng); nếu nhiều biến thể thì dừng, không tự gộp. Seeder chỉ bổ sung khi thiếu. Không đổi DB/mail hoặc container khác. GET theo project vẫn kiểm VIEW_PROJECT; API ghi loại theo project cũ trả410. Sau deploy kiểm Task mặc định trên form issue/backlog và tab cấu hình loại đã bỏ; Hủy để không tạo dữ liệu demo. Rollback dùng hai image trước phát hành, giữ backup DB và kiểm liên kết legacy nếu sau phát hành đã xóa danh mục.
