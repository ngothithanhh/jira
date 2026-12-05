# E1 — Xác minh email

Đăng ký tạo lượt xác minh và đưa thư vào hàng đợi trong cùng transaction. Backend gửi mã qua SMTP bằng `JavaMailSender`. Xác minh OTP mới tạo user và audit. Người dùng đăng nhập sau bước xác minh. Tài khoản legacy giữ email đang lưu, đăng nhập và xác minh email từ trang Tài khoản.

## Migration và cấu hình local

Xác nhận đúng máy chủ, database và người dùng trước khi sao lưu. Với database đã được quản lý bằng ledger migration:

```powershell
psql -X -h 127.0.0.1 -p 5432 -U $DbUser -d $DbName -v ON_ERROR_STOP=1 -c 'select current_database(), current_user, inet_server_port()'
pg_dump -h 127.0.0.1 -p 5432 -U $DbUser -d $DbName -Fc -f $BackupFile
pwsh -NoProfile -File .\scripts\migrate.ps1 -Database $DbName -HostName 127.0.0.1 -Port 5432 -UserName $DbUser
```

Dùng PostgreSQL client cùng phiên bản với server. Migration `012_email_verification.sql` chạy sau `011`. Nếu preflight báo các `users.user_id` trùng email chuẩn, đối chiếu dữ liệu rồi chạy lại. Với DB legacy chưa có ledger, xác minh schema và quy trình nhận quản lý ledger trước khi dùng script migration.

Đặt `MAIL_ENABLED=true`, `MAIL_PROVIDER=smtp`, `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME` và `MAIL_PASSWORD` theo mẫu cấu hình. Với SMTP cổng 587 có xác thực và STARTTLS, đặt `SMTP_AUTH=true` và `SMTP_STARTTLS=true`. Đặt `MAIL_SENDER_ADDRESS` nếu máy chủ SMTP cho phép một địa chỉ gửi khác tên đăng nhập. Sinh riêng `VERIFICATION_HMAC_KEY` và `MAIL_ENCRYPTION_KEY`, mỗi khóa là 32 byte ngẫu nhiên mã hóa Base64. Giữ khóa ngoài Git và giữ ổn định qua restart. Sau migration, chạy BE và FE cùng phiên bản. FE trỏ `BACKEND_API_URL` đến đường dẫn `/api` của BE và đặt `APP_ORIGIN` đúng origin trình duyệt. [Mẫu cấu hình](application-example.properties)

Địa chỉ mới dùng dạng ASCII cho phép domain punycode. PostgreSQL dùng collation `"C"` cho biểu thức chuẩn hóa để chữ hoa ASCII có cùng cách so sánh với Java. Email legacy dùng chuỗi lưu trong DB khi cấp JWT và gửi thư. `getRemoteAddr()` là nguồn IP của BE. Khi BE thấy IP chung của BFF thì dùng chung hạn mức IP, đồng thời vẫn đếm riêng theo email. Hạ tầng muốn nhận IP gốc cần cấu hình tầng HTTP chỉ tin proxy do hệ thống quản lý và phải loại bỏ header do client tự gửi.

## Nghiệm thu

1. Mở `/app/sign-up` và điền email có thể nhận thư. Bấm Tạo tài khoản để mở popup nhập OTP. Kiểm F5 và xem trạng thái giao thư. Kiểm hộp thư đến hoặc thư rác sau khi máy chủ email chấp nhận yêu cầu.
2. Nhập sai mã một lần, rồi nhập đúng mã. Sau `204`, đăng nhập bằng thông tin vừa đăng ký. Mở `/app/account` để thấy email đã xác minh.
3. Với email thử khác, chờ hết 60 giây rồi Gửi lại mã. Mã cũ bị từ chối. Từ một tab khác, bấm Sửa email và tạo lượt mới. Tab cũ sẽ báo lượt xác minh đã đổi nếu bấm Xác minh hoặc Gửi lại.
4. Với tài khoản legacy có inbox thử và `email_verified_at IS NULL`, đăng nhập, mở `/app/account`, bấm Gửi mã xác minh rồi nhập OTP. Tải lại và kiểm phiên đăng nhập vẫn sử dụng được.
5. Đăng ký lại bằng email đã tạo hoặc biến thể viết hoa của email đó. Kiểm phản hồi `409`, rồi đăng nhập với mật khẩu cũ.

## Kiểm tự động

`EmailVerificationIT` dựng Spring Boot trên PostgreSQL riêng, áp `011` và `012`, rồi dùng `JavaMailSender` gửi email tới máy chủ SMTP giả lập trên loopback. Hộp thư test giữ OTP trong RAM. Bộ test kiểm tra đăng ký, xác minh, gửi lại mã, thao tác đồng thời, rollback audit, tài khoản legacy, trạng thái mail và email trùng.

Để chạy cả Chromium, build FE trước, đặt `E1_FE_ROOT` trỏ root FE, `E1_NODE_EXE` trỏ Node và tùy chọn `PLAYWRIGHT_MODULE`, `CHROMIUM_PATH`, `NEXT_DIST_DIR`. Từ BE chạy `pwsh -NoProfile -File .\scripts\test-postgres.ps1 -JavaHome $JavaHome -WithUnit`. Test dựng Next production và Chromium trên loopback rồi dừng khi xong. Kiểm BFF mock riêng từ FE bằng `node --experimental-strip-types --test tests/connected-email-verification.test.mjs`.
