# Bàn giao deploy Scrum — 07/12/2026

## Địa chỉ và phạm vi

- Website: **https://scrum.vteach.site/app**; đăng nhập `/app/sign-in`.
- VPS: `163.61.73.78`, Ubuntu 22.04, thư mục `/opt/scrum`, Compose project `scrum-prod`.
- Next chỉ publish `127.0.0.1:13130`; BE và PostgreSQL dùng mạng riêng, không publish ra host.
- Domain gốc `vteach.site` và các app HRM/VTeach/mail giữ nguyên. Nginx chỉ thêm file site Scrum; hash cấu hình Nginx toàn cục trước/sau trùng nhau.

## Phiên bản thực tế đang chạy

| Thành phần | Image | Source |
|---|---|---|
| Backend | `scrum-backend:9f5d01479e0b` | BE `9f5d01479e0bf1b59391189df210b489bde4ce9d` |
| Frontend | `scrum-frontend:6ca86fb0af95-47675333334-1` | FE `c5c662a66cbfb5b4dc9a0582c615304de66ab6f0` |
| Database | `postgres:18-alpine` | DB `scrum_prod`, app login `scrum_app`, owner `scrum_owner` |

BE không cần restart khi sửa gói FE; các commit BE sau `9f5d014` ở đợt này thay bộ deploy/tài liệu. Image mới build BE `6ca86fb` cũng đã tải nhưng chưa thay backend đang chạy. Đối chiếu file `/opt/scrum/deployed-release.txt` và image ID trước khi nâng cấp, không suy phiên bản runtime chỉ từ HEAD của repo.

Image được build trên GitHub Actions, kiểm checksum khi chuyển. Lượt build đầu: [47672694001](https://github.com/ngothithanhh/jira/actions/runs/47672694001). Lượt sửa layout FE: [47675333334](https://github.com/ngothithanhh/jira/actions/runs/47675333334), đã kiểm HTML prerender có root html và stylesheet.

## Dữ liệu mẫu sạch

DB mới, không import DB local. Có 16 migration `000–015`, 2 project, 2 Scrum board, 8 cột (4 cột mỗi board), 6 sprint, 17 issue, comment, notification và audit.

- `SHOP` — Cửa hàng trực tuyến: PM sở hữu, developer/tester tham gia.
- `TEAM` — Cổng thông tin nội bộ: tài khoản outsider sở hữu; minh họa rằng người sở hữu project này không tự xem được SHOP.
- Mỗi project có sprint CLOSED, ACTIVE và FUTURE; velocity/burndown dùng các snapshot tạo qua start/chuyển trạng thái/complete thật. Không ngụy tạo lịch sử ngày trước đó.
- Người dùng và membership là fixture khởi tạo, không phải bằng chứng đã chạy OTP/chấp nhận lời mời cho các địa chỉ mẫu.

Admin mặc định `admin@jira.com` bị khóa ngay trước lần BE boot đầu. Admin mới là `admin@scrum.example.test`. Tài khoản mẫu khác dùng tên pm/dev/tester/outsider. Mật khẩu ngẫu nhiên chỉ nằm trong file private trên máy triển khai và `/opt/scrum/tools/credentials.local.json` quyền 600, không có trên Git, image hoặc tài liệu này.

## Cấu hình production

- `.env.production` trong `/opt/scrum` quyền 600, thư mục cha quyền 700.
- `APP_ORIGIN` và public URL đều `https://scrum.vteach.site`; toàn bộ request vào Next BFF, không proxy `/api` trực tiếp sang Spring.
- Theo yêu cầu chủ sở hữu, cả ba container có `HostConfig.Memory=0`; không đặt trần heap/Metaspace Java hoặc heap Node bằng cấu hình deploy. CPU, pool kết nối, thread và xoay vòng log vẫn được cấu hình riêng.
- Cả ba container dùng restart policy `unless-stopped`, đã kiểm bằng Docker inspect. Chưa reboot VPS để kiểm thử vì máy còn chạy các ứng dụng khác.
- VPS dùng chung khoảng 3,8 GiB RAM, không có swap. Đây là lựa chọn demo được chủ sở hữu chấp thuận, không phải kết quả benchmark hay bảo đảm đủ tài nguyên khi tải tăng.
- Gmail SMTP đã bật với auth/STARTTLS. Khóa JWT, mã hóa outbox và HMAC xác minh được tạo riêng, không dùng khóa local cũ.
- SSL cấp riêng cho Scrum, lịch gia hạn Certbot và hook `/etc/letsencrypt/renewal-hooks/deploy/scrum-nginx.sh`; hook chỉ reload khi chứng chỉ Scrum được gia hạn và `nginx -t` thành công.
- Log Nginx của riêng Scrum: `/opt/scrum/access.log`, `/opt/scrum/error.log`.

## Kiểm tra thực tế

| Kiểm tra | Kết quả |
|---|---|
| FE unit/contract/model | 182/182 pass |
| Linux production build | Pass, gồm kiểm root HTML/CSS |
| Migration Linux trên VPS | 000–015 thành công; chạy lại không lỗi, checksum/ledger được giữ |
| Chromium qua domain HTTPS | 14 checks pass; không có uncaught page errors; lượt cuối qua DNS mặc định, không ghim IP |
| Tạo issue từ UI | Lưu và đọc lại đúng DB; issue test và các tài nguyên con đã cleanup |
| Comment và attachment | Ghi/đọc comment; upload, tải byte nội dung và xóa attachment PostgreSQL local qua BFF thật |
| Board/báo cáo | Đúng 4 cột map status/thứ tự; render card sprint ACTIVE; API summary, burndown, velocity có snapshot |
| Quyền | User ngoài SHOP chỉ thấy TEAM; đọc SHOP và admin overview trả 403 |
| Xác thực | Cookie Secure/HttpOnly, foreign Origin bị chặn; kiểm giá trị cookie refresh đã đổi sau refresh, logout thành công |
| Audit và quản trị | Overview, ma trận quyền, audit toàn hệ thống và theo project đọc thành công |
| Notification | Developer có notification phân công thật |
| IP qua proxy | Request VERIFY với proof ngẫu nhiên không gửi email; HMAC rate-limit DB khớp IP thật ở log Nginx và không khớp XFF giả |
| Mail thật | Sau xác nhận riêng của chủ sở hữu, đúng 1 OTP được Gmail SMTP chấp nhận (`PROVIDER_ACCEPTED`); chưa đọc Inbox hoặc xác minh mã OTP thật |
| Các app cũ | 18 container giữ nguyên ID; HTTP baseline HRM prod/test 302/302, VTeach/webmail 200/200, giống trước deploy |
| Trạng thái cuối | Ba container Scrum healthy, không restart/OOM kill; không ghi nhận kernel OOM trong khoảng kiểm tra |

Đây là smoke test production, không phải kiểm hết mọi trường hợp hoặc kiểm tải. Các số liệu BE unit/PostgreSQL integration của đợt merge trước nằm ở `INTEGRATION_AUDIT_2026_12_06.md`; không tính chúng thành các test vừa chạy trên VPS.

## Lỗi triển khai đã xử lý

1. Metaspace 96 MiB quá thấp gây lỗi trong xác thực ở lần thử private đầu. Đã dừng riêng BE; sau chỉ đạo mới, bỏ các trần bộ nhớ thủ công. Lỗi Metaspace ban đầu không phải kernel OOM kill và không được tính là trạng thái healthy đã nghiệm thu.
2. Build FE tại WORKDIR `/app` làm module layout gốc/nested trùng trong gói Linux. Chuyển build sang `/workspace/frontend`, runtime `/srv/frontend`, thêm guard HTML/CSS trong Dockerfile.
3. aaPanel kế thừa `proxy_cache` ở `http{}` nên vẫn trả HTML cũ sau thay image. Đã tắt cache/bypass riêng location proxy của Scrum; không purge cache chung hoặc đổi site khác.
4. API tạo board đã có ba cột mặc định. Seed dùng lại chúng, thêm review và chuẩn hóa thứ tự; dọn đúng các cột mẫu ban đầu chưa map ở lượt seed trước.
5. Seed checkpoint kiểm user/catalog/project/issue hiện tại trước khi tiếp tục, không tin ID lưu từ một DB khác.

## Vận hành và rollback

Xem `deploy/README.md` cho thứ tự bootstrap, cấu hình và rollback. Mọi lệnh phải chỉ rõ project:

```bash
cd /opt/scrum
docker compose -p scrum-prod --env-file .env.production -f compose.production.yml ps
docker compose -p scrum-prod --env-file .env.production -f compose.production.yml logs --tail=100 backend frontend
```

Backup đã tạo trước sửa FE: `/opt/scrum/backups/seeded-before-fe-rebuild.dump`, định dạng custom đã kiểm bằng `pg_restore --list`. Bản phát hành/image đầu vẫn được giữ để đối chiếu, nhưng FE đầu có lỗi layout nên không dùng làm bản rollback khỏe.

Sau smoke test có bản backup sạch và manifest của bản đang chạy. Trước cập nhật sau phải backup DB cùng file env/manifest. Không dùng `down -v`, không restore sang DB của app khác. Nếu schema tương thích chỉ thay tag BE/FE; nếu không phải phục hồi riêng DB Scrum cùng phiên bản tương ứng.

Log và screenshot trên máy triển khai nằm trong `outputs/deploy-scrum/`, có file private riêng nên không commit cả thư mục. Browser suite có thể chạy lại bằng `tests/production-deploy.browser.cjs` trong repo FE với credential/state được chỉ định rõ. Lượt đầu ghim IP vì negative cache DNS cục bộ, vẫn kiểm chứng chỉ/SNI HTTPS; lượt cuối đã qua DNS mặc định mà không cần ghim IP hoặc tắt kiểm TLS.
