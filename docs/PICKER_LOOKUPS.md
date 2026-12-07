# Bộ chọn đối tượng có tìm kiếm

Phạm vi: công việc cha, phân công/lọc người phụ trách ở Issue/Board/Backlog, chọn board/sprint và project trong báo cáo. Bộ chọn sprint đích trong Backlog có tìm theo danh sách kế hoạch đã tải; chưa thay luồng chuyển sprint hoặc thông báo nổi.

## Luồng đọc

1. FE nhận actor từ phiên; projectId lấy từ route dự án đã qua gate. Mở picker/nhập từ khóa chỉ GET, không ghi nghiệp vụ.
2. `ConnectedEntityPicker` chờ 300ms, gọi trang20 kết quả. Query key có actor/project/kind/state/keyword/selectedId; request cũ nhận AbortSignal. ID lựa chọn được giữ riêng, không tự thay bằng dòng đầu khi đổi từ khóa hoặc phân trang.
3. BFF whitelist lookup GET, giới hạn keyword200 ký tự, page0..100000, size1..50, ID int dương; không chuyển actorId hoặc URL từ browser. Cookie/Bearer và cache private/no-store giữ luồng xác thực cũ.
4. `LookupService` kiểm VIEW_PROJECT trước đọc member/board/sprint. Project lookup chỉ trả project có lead/membership của actor; SYSTEM_ADMIN thấy toàn bộ. SQL bind toàn bộ giá trị và phân trang tại DB, coi `%`, `_`, `!` là chữ người dùng gõ, không dùng như wildcard.
5. Kết quả gồm `items,page,size,totalItems,totalPages,selected`. `selected` tra riêng không áp keyword nhưng vẫn áp quyền/project/state; không còn hợp lệ trả null. Vì vậy nhãn và dấu chọn vẫn có khi ID ngoài trang đầu, không lộ tên đối tượng khác project.
6. Chọn trả ID cho form/controller cũ; lúc lưu BE vẫn kiểm quyền, membership, project và version như trước. Không có mutation mới trong tính năng này.

## API bổ sung

| GET | Đối tượng |
|---|---|
| `/api/lookups/projects` | Project được phép xem; tên/mã |
| `/api/projects/{projectId}/lookups/members` | Thành viên đúng project; họ tên/username/email |
| `/api/projects/{projectId}/lookups/boards` | Board SCRUM đúng project; tên |
| `/api/projects/{projectId}/lookups/sprints` | Sprint đúng project; tên, state ALL/OPEN/STARTED/FUTURE |

Query: `keyword`, `page`, `size`, `selectedId`; riêng sprint có `state`. Mặc định keyword rỗng, page0, size20, stateALL. OPEN gồm ACTIVE/FUTURE; STARTED gồm ACTIVE/CLOSED; FUTURE chỉ bản nháp. Project/member/board không hỗ trợ state khác ALL. Thứ tự sprint ưu tiên ACTIVE → FUTURE → CLOSED, sau đó ID giảm dần; các nguồn khác ID tăng dần.

Công việc cha dùng lại `/api/projects/{projectId}/issues/search` với keyword/page/size20; đọc ID đã chọn bằng issue detail và kiểm project, không thêm API list riêng. API cũ trả danh sách đầy đủ giữ tương thích cho các caller khác. Backlog vẫn cần dữ liệu kế hoạch đầy đủ để xếp thứ tự; không coi lookup là thay đổi cách tải card/lịch sử dự án.

## Trải nghiệm và cache

- Popup có ô tìm, vùng cuộn, tải thêm, loading/error/retry, bàn phím mũi tên/Enter/Escape. Enter khi loading/error không chọn dòng cũ hoặc submit form bên ngoài.
- Người trùng tên được phân biệt bằng username/email. Phân công và bộ lọc đều lưu users.user_id; riêng preview không kết nối giữ cách lọc theo tên.
- ID chọn ngoài trang được ghim vào danh sách, đánh dấu rõ. Tìm không khớp vẫn giữ lựa chọn, không âm thầm gỡ giá trị form.
- Đổi tài khoản/project remount picker, không giữ keyword/page/label của scope cũ. Lookup cache được invalidate theo actor khi sửa issue/board/sprint/project, thay membership, nhận lời mời hoặc đổi tên hồ sơ.
- Ưu tiên, trạng thái cố định, số dòng/trang và role ít giá trị tiếp tục dùng select. Không thêm thư viện UI mới.

## Hợp đồng và kiểm thử

- OpenAPI bổ sung: [picker-lookups.openapi.json](../postman/specs/picker-lookups.openapi.json).
- Collection15request: [picker-lookups](../postman/collections/picker-lookups/.resources/definition.yaml), đăng ký trong `.postman/resources.yaml`; không có workspace cloud được bind/publish. CLI chưa đăng nhập nên lint spec chạy syntax, không phải governance. Collection chạy local `--no-report-events`; không dùng `--output` vì phiên CLI yêu cầu đăng nhập cho cờ đó.
- Đặt `base_url`, `pm_email/pm_password`, `outsider_email/outsider_password`, `project_id/member_id/board_id/future_id` trong environment **private** của DB QA. Không commit credential/report response chứa phiên.
- Chạy `postman collection run postman/collections/picker-lookups -e PRIVATE_ENV --no-report-events`. Fixture QA phải có >60members, >20project/board, người trùng tên, member/board được chọn ngoài trang đầu và sprint FUTURE để kiểm scope state. Các email/thư giả không gửi ra ngoài.
- `node postman/verify-contract.cjs` (Ajv qua `AJV_MODULE` khi cần) kiểm schema nhận selected:null/object và từ chối object sai ID/state.
- FE có `tests/connected-lookups.test.mjs` kiểm whitelist/cookie/query forwarding, và `tests/connected-pickers.browser.cjs` kiểm browser thật. Browser write test cố định localhost3135, không chạy QA fixture/mutation vào VPS.

DB QA riêng `scrum_picker_qa` trên loopback55433, BE8085, FE3135; nạp từ backup demo vào DB mới, thêm fixture để kiểm phân trang. Không thay schema hay migration, không sửa dữ liệu demo VPS. Kết quả build/test cụ thể được ghi trong handoff của bản phát hành; không suy ra test tải hoặc mọi tình huống đồng thời từ smoke test.

Acceptance ngày07/12/2026: package BE và build production FE đạt; 267 unit BE, 184 test FE/BFF, 15request/26assertion Postman QA đều đạt. Browser QA đạt9nhóm: parent phân trang/bàn phím/lưuID; người trùng tên và ghim; lỗi/retry; Backlog lọcID; board ngoài trang/F5; renameboard làm mới cache; project/sprint lịch sử; mobile và request giới hạn; đổi phiên/scope. Review độc lập đã đóng lỗi pinselected, Enter khi lỗi, cacheinvalidation và schema nullable. Không thực hiện kiểm thử tải hoặc cưỡng bức lỗi production.
