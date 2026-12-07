# Xác nhận chuyển công việc và phản hồi trong trang

## Người dùng thao tác

Kéo task giữa Backlog/sprint hoặc chọn “Chuyển tới …” trong menu chỉ mở hộp:

> **Chuyển công việc**
> Phạm vi sprint sẽ thay đổi.
> **SHOP-16** sẽ được chuyển từ **Sprint4** sang **Sprint5**.
> **Hủy** — **Xác nhận**

Hủy/Escape không gọi API. Xác nhận gửi một POST, khóa double-click và giữ hộp đến khi server xác nhận. Kéo sắp xếp trong cùng nhóm dùng luồng rank cũ, không hỏi lại. Nội dung giữ tên/mã snapshot đã mở; refetch đổi nguồn/đích/tên thì khóa xác nhận, không âm thầm sửa câu người dùng đang duyệt.

## API và transaction

POST `/api/projects/{projectId}/issues/{issueId}/sprint-move`, body bắt buộc có cả `sourceSprintId` và `targetSprintId`; mỗi field là ID sprint dương hoặc null=backlog. Response thành công204 không có body. Actor lấy JWT; không nhận actor/permission/project từ body.

1. Kiểm nguồn khác đích, project tồn tại và MANAGE_SPRINT trước giữ khóa.
2. Khóa hàng projects cùng cơ chế add/remove/start/complete. Refresh lead/membership actor rồi kiểm quyền lại để chặn role vừa bị thu hồi khi request chờ khóa.
3. Đọc lại issue, source/target và mọi liên kết ACTIVE/FUTURE của issue; phải cùng project, sprint chưa CLOSED và nguồn kỳ vọng phải khớp duy nhất với nguồn hiện tại. Sai trả400/403/404/409 trước ghi.
4. Xóa đúng liên kết nguồn mở, tạo liên kết đích với added_at mới và position=null; reset issues.backlog_position. Giữ lịch sử CLOSED, trạng thái issue, quan hệ cha và phân công.
5. Flush, ghi audit MOVE_SPRINT_ISSUE theo project/issue rồi capture ACTIVE snapshot trong cùng transaction. Không đổi commitment đã chốt hoặc completed của sprint đóng. Lỗi audit/metric/DB rollback cả lượt, không có bước gỡ đã commit riêng.

Hai request cùng nguồn tranh khóa project: lượt đầu chuyển; lượt sau đọc lại nguồn và trả409. Đây là kiểm nguồn hiện tại, không phải bảo đảm exactly-once cho mọi lịch sử ABA hoặc request tự gọi ngoài ứng dụng.

FE vẫn dùng khóa phiên/kiểm actor/completion cũ qua BFF. Timeout/network/5xx không tự gửi lại. Latch trong bộ nhớ tab theo actor:project giữ qua điều hướng nội bộ; full reload đọc lại DB rồi mới cho chuyển tiếp. Tác vụ có response204 nhưng lỗi xác nhận phiên không được báo như cả chuỗi đã hoàn tất.

Các API add/remove cũ giữ tương thích; UI connected dùng endpoint atomic mới. Không có migration. BE phải phát hành trước hoặc cùng cửa sổ bảo trì với FE.

## Phản hồi trong giao diện

Các trang /app không mount Sonner toaster. Thành công hiển thị một dòng trong nội dung, tự ẩn4giây hoặc người dùng đóng; lỗi ở form/hộp thoại của thao tác, không nhân đôi thành popup. Chuông Notification giữ luồng hiện có.

Đổi phiên xóa phản hồi nghiệp vụ của tài khoản trước. Đăng ký/đổi mật khẩu/đăng xuất chưa xác nhận và tự khóa tài khoản dùng mã notice whitelist lưu riêng tab, tối đa10phút; trang đăng nhập đọc một lần và trình bày ngay trong form. Không lưu credential, lỗi tùy ý hoặc dữ liệu task vào notice. Các tuyến legacy/preview giữ host riêng; không dùng các tuyến đó thay cho /app production.

## Kiểm thử và vận hành

- Unit BE kiểm nguồn cũ, thiếu quyền, đích khác project và CLOSED.
- PostgreSQL test dùng cluster mới55432, kiểm lịch sử CLOSED, commitment/scope, rollback khi metric lỗi, hai transaction chuyển tranh khóa và role/membership đã bị thu hồi trong persistence context.
- FE/BFF test kiểm body đủ hai field nullable, Origin/session, một POST204, snapshot hộp xác nhận, notice và phạm vi uncertain.
- Browser write test `tests/connected-sprint-move.browser.cjs` chỉ chạy QA localhost3136, BE8086/DB scrum_move_qa trên55433; không dùng fixture hoặc mutation test vào VPS. Kiểm Hủy, double-click, kéo/menu, stale409, response mất sau commit, điều hướng nội bộ/reload, mobile, hồ sơ và notice đăng nhập.
- Hợp đồng: `postman/specs/sprint-move.openapi.json`; collection13request ở `postman/collections/sprint-move`. Credential trong environment private; chạy local với --no-report-events, không publish workspace cloud.
- Microsoft JDK17 local từng crash C2 compiler thread (EXCEPTION_ACCESS_VIOLATION); lượt kiểm local chạy với JAVA_TOOL_OPTIONS=-XX:TieredStopAtLevel=1. Không thay cấu hình Java/memory trên VPS vì workaround này.
- Deploy chỉ image BE/FE Scrum, giữ APP_DB_NAME và dữ liệu demo; backup trước, kiểm imageID/DB/privateAPI/HTML trước mở proxy, rollback image cũ nếu lỗi. Không restart PG hoặc ứng dụng khác.

Kết quả local ngày 07/12/2026: BE 271 unit PASS; PostgreSQL 116 ca, 0 lỗi và 1 skip có sẵn; Postman 13 request/13 assertion PASS trên QA thật. FE 165 connected + 7 planning + 18 ui-demo PASS và build production PASS. Browser QA đạt 9 nhóm kiểm tra kể trên. Review độc lập đã đóng hai finding về kiểm lại quyền sau khóa và latch uncertain qua điều hướng. Kiểm tra này không bao phủ mọi trình duyệt hoặc mọi trường hợp mạng; không gửi email thật.
