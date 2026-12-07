# Ảnh đại diện người dùng

Avatar mặc định giữ chữ cái theo tên. Người dùng mở **Tài khoản → Đổi ảnh**, chọn JPG/PNG, xem trước rồi **Lưu ảnh**. **Hủy ảnh** không gọi API ghi. **Gỡ ảnh** có xác nhận và trở về chữ.

FE nhận file tối đa 2 MiB, mỗi chiều tối đa 4096 px, cắt giữa thành JPEG 256×256. BE kiểm byte ảnh thật, JPEG tối đa 128 KiB, chiều tối đa 1024 px trước decode rồi chuẩn hóa JPEG 256×256, bỏ metadata. Body JSON thực tối đa 192 KiB; không nhận URL, SVG hoặc ID người dùng trong body.

## Lưu trữ và quyền

Migration `016_user_avatars.sql` thêm bảng `user_avatars`: khóa chính/FK `user_id → users.user_id`, `avatar_base64` dạng JPEG Base64 thuần hoặc NULL, `version`, `updated_at`. Không nhúng ảnh vào danh sách user/issue và không sửa tên, email, role, `auth_version` hay cấu trúc công việc cha/con.

- `GET /api/users/{userId}/avatar?projectId=...`: chính mình hoặc SYSTEM_ADMIN đọc trực tiếp. Người khác cần VIEW_PROJECT và người được xem là thành viên/lead cùng project. Kiểm quyền trước khi đọc ảnh. Chưa có ảnh trả `avatarBase64: null`; chưa từng thay ảnh có version 0.
- `PUT /api/account/avatar`: body chỉ gồm `imageBase64` (JPEG data URL) và `expectedVersion` (số nguyên an toàn ≥0). Actor lấy từ JWT. Trả snapshot `{userId, avatarBase64, version}`.
- `DELETE /api/account/avatar?expectedVersion=N`: trả 204; GET lại để lấy version thật. Giữ hàng và tăng counter sau gỡ để ngăn bản nháp cũ ghi lại ảnh. Gỡ ảnh đã trống hoặc lưu lại đúng ảnh hiện tại là no-op khi version khớp.

PUT/DELETE khóa hàng users trước đọc và so version. Ảnh/counter/audit cùng transaction; sai version trả 409, không tự retry. Lỗi DB trong API avatar trả 503, giấu SQL, không giả thành lỗi đăng nhập. GET/PUT không cho shared cache. FE cache theo actor/project/user và lazy load gần viewport; mất quyền/lỗi tải trở về chữ. Kết quả ghi chưa rõ khóa lưu tiếp đến khi reload, kể cả khi người dùng chuyển trang giữa lúc request đang chạy.

## Kiểm thử có thể chạy lại

- `mvnw.cmd clean verify`: unit/service/MockMvc, codec và các hồi quy hiện có. Không coi đây là kiểm thử PostgreSQL thật.
- `postman spec lint postman/specs/avatars.openapi.json --issueType syntax --no-report-events`
- `postman collection lint postman/collections/avatars-qa`
- `postman collection run postman/collections/avatars-qa -e <private-environment.json> --no-report-events`: 18 request chỉ cho loopback `http://127.0.0.1:8086/api`. Environment ngoài Git chứa `base_url`, token owner/dev/outsider và ID owner/outsider/project; collection quản lý version trong lần chạy. Owner QA phải bắt đầu không có ảnh. Không dùng production hoặc tài khoản thật.
- `AVATAR_QA_FIXTURE=<private-fixture.json> node scripts/test-avatars-postgres.cjs`: PostgreSQL QA riêng `127.0.0.1:55433/scrum_move_qa`, role `regression`; fixture có `base_url`, `dev_id`, `dev_token`. Kiểm hai PUT cùng version, DB/audit, rollback khi audit lỗi, `auth_version` không đổi. Script tạo trigger lỗi chỉ trên QA và gỡ trong finally, kết thúc gỡ ảnh QA. Không chạy đồng thời với bộ kiểm dùng cùng tài khoản.
- FE `npm run test:regression`, `npm run build`; browser `tests/connected-avatars.browser.cjs` hướng dẫn biến môi trường tại đầu file: chọn/hủy, lưu/gỡ thật QA, header/member, reload, lỗi503 được chặn ở browser để kiểm khóa qua chuyển trang.

Không publish collection, token hoặc kết quả có credential lên Postman cloud. Các test cố ý gây lỗi phải dùng DB QA riêng.

## Phát hành và rollback

Backup DB runtime hiện tại, env, image ID trước khi chạy migration 016. Kiểm ledger/checksum cùng transaction và cấp CRUD bảng mới cho runtime role. Đổi riêng hai image Scrum BE/FE; giữ cấu hình mail, DB, các site/container khác. Schema chỉ thêm bảng nên bản BE/FE cũ có thể chạy lại mà giữ bảng/ảnh, không drop bảng hoặc restore DB để rollback giao diện.
