import json,pathlib,sys,csv,html
from reportlab.pdfgen import canvas
from reportlab.pdfbase import pdfmetrics
from reportlab.pdfbase.ttfonts import TTFont
from reportlab.lib.colors import HexColor
from reportlab.lib.utils import simpleSplit
root=pathlib.Path(sys.argv[1]);out=root/'attachments';out.mkdir(parents=True,exist_ok=True)
pdfmetrics.registerFont(TTFont('Arial','C:/Windows/Fonts/arial.ttf'))
pdfmetrics.registerFont(TTFont('ArialBold','C:/Windows/Fonts/arialbd.ttf'))
docs=[
 ('SHOP.E1','VM-REQ-01_Tai-khoan-va-dia-chi.pdf','Tài khoản và địa chỉ nhận hàng','Nguyễn Minh Anh',[
 ('Mục tiêu','Khách có một danh tính đã xác minh và quản lý được địa chỉ nhận hàng. Giảm lỗi nhập lại thông tin khi đặt đơn tiếp theo.'),
 ('Luồng chính','Nhập email và mật khẩu → xác minh mã → đăng nhập → bổ sung hồ sơ → thêm địa chỉ → chọn địa chỉ mặc định.'),
 ('Quy tắc đã thống nhất','Email là định danh; mã xác minh có hạn dùng; một tài khoản chỉ có một địa chỉ mặc định. Đơn đã xác nhận giữ bản chụp địa chỉ, không bị đổi theo hồ sơ.'),
 ('Tình huống cần kiểm tra','Hai lần xác minh cùng mã; thay đổi phiên ở tab khác; địa chỉ không còn phường phù hợp khi đổi tỉnh; không còn địa chỉ mặc định sau cập nhật một phần.'),
 ('Điều kiện nghiệm thu','Không tạo tài khoản trước xác minh. Tải lại trang vẫn giữ địa chỉ đã lưu. Đăng xuất ở một tab làm các tab còn lại xóa dữ liệu cá nhân.')]),
 ('SHOP.E2','VM-REQ-02_Danh-muc-va-ton-kho.pdf','Khám phá sản phẩm và tồn kho','Nguyễn Thùy Linh',[
 ('Mục tiêu','Người mua tìm được đúng sản phẩm, biết biến thể còn hàng và hiểu lý do không thể mua.'),
 ('Dữ liệu hiển thị','Mã SKU, tên hàng, thương hiệu, giá niêm yết, giá bán, màu hoặc dung lượng, tình trạng tồn kho. Giá hiển thị phải gắn với biến thể đang chọn.'),
 ('Hành vi bộ lọc','Danh mục, thương hiệu, khoảng giá và chỉ còn hàng kết hợp cùng lúc. Đổi điều kiện đưa trang về đầu; Back/Forward phục hồi URL.'),
 ('Tìm kiếm','Tìm đúng SKU trước, tìm theo tên sau. Chuẩn hóa khoảng trắng nhưng không làm mất dấu gạch ngang trong mã hàng.'),
 ('Điều kiện nghiệm thu','Count khớp danh sách; phân trang không trùng; biến thể hết hàng không tự chuyển sang biến thể khác để bật nút mua.')]),
 ('SHOP.E3','VM-REQ-03_Gio-hang-va-thanh-toan.pdf','Giỏ hàng và thanh toán','Bùi Đức Huy',[
 ('Mục tiêu','Khách xác nhận đúng số tiền và chỉ tạo một đơn cho mỗi lần thanh toán.'),
 ('Luồng xác nhận','Chọn biến thể → cập nhật giỏ → kiểm mã ưu đãi → lấy phí giao hàng → chốt báo giá → xác nhận → kiểm trạng thái đơn.'),
 ('Tính tiền','Tạm tính là tổng giá bán nhân số lượng. Tổng phải trả bằng tạm tính trừ ưu đãi hợp lệ cộng phí vận chuyển. Server là nơi chốt tiền cuối cùng.'),
 ('Chống trùng','Mã yêu cầu được giữ nguyên khi kiểm tra kết quả. Timeout chưa rõ kết quả không được diễn giải thành thanh toán thất bại chắc chắn.'),
 ('Điều kiện nghiệm thu','Đổi địa chỉ làm tính lại phí; giảm số lượng dưới ngưỡng làm mất ưu đãi; bấm lặp không sinh hai đơn; lỗi mạng giữ được bản nháp.')]),
 ('SHOP.E4','VM-REQ-04_Van-hanh-don-va-tra-hang.pdf','Theo dõi đơn và trả hàng','Lê Thu Hà',[
 ('Mục tiêu','Khách hiểu đơn đang ở bước nào và gửi được yêu cầu trả hàng đúng chính sách.'),
 ('Timeline','Các mốc xác nhận, đóng gói, bàn giao và giao thành công dùng thứ tự event ổn định. Cùng giây phải có khóa phụ, không đảo thứ tự sau F5.'),
 ('Yêu cầu trả hàng','Chọn sản phẩm thuộc đơn, số lượng, lý do và ảnh minh chứng. Giới hạn thời gian được tính từ mốc giao thành công.'),
 ('Phạm vi dữ liệu','Khách chỉ đọc đơn của mình. Nhân viên chăm sóc khách hàng chỉ thấy các trường phục vụ hỗ trợ; dữ liệu không cần thiết phải che.'),
 ('Điều kiện nghiệm thu','Không trả quá số đã nhận; tệp lỗi không xóa lý do đã nhập; thông báo chỉ rõ tên tệp không hợp lệ và cách khắc phục.')]),
 ('TEAM.E1','OH-REQ-01_Quan-ly-tai-san.pdf','Bàn giao và thu hồi tài sản','Phạm Quốc Bảo',[
 ('Mục tiêu','Mỗi thiết bị xác định được người đang giữ và chuỗi bàn giao có chứng từ.'),
 ('Định danh','Mã tài sản và serial là hai trường riêng. Tra cứu bằng mã không được ghép nhầm thiết bị cùng model.'),
 ('Bàn giao','Chọn nhân viên hoạt động, ghi phụ kiện đi kèm và ngày nhận. Một tài sản không được cấp phát cho hai người đồng thời.'),
 ('Thu hồi','Kết thúc lượt sử dụng, ghi người nhận lại và tình trạng. Không xóa lịch sử hoặc thay người nhận trên biên bản cũ.'),
 ('Điều kiện nghiệm thu','Tài sản đã bàn giao không còn trong kho; hai request cấp phát chỉ có một lượt thành công; tệp biên bản tải lại được.')]),
 ('TEAM.E2','OH-REQ-02_Tiep-nhan-ho-tro-IT.pdf','Tiếp nhận và điều phối hỗ trợ IT','Hoàng Tiến Dũng',[
 ('Mục tiêu','Nhân viên gửi yêu cầu có đủ bằng chứng; IT nhận việc rõ ràng và phản hồi đúng đối tượng.'),
 ('Nhóm sự cố','Tài khoản, kết nối mạng và thiết bị có hướng dẫn mô tả riêng. Người gửi chọn mức ảnh hưởng một người, một phòng ban hoặc toàn văn phòng.'),
 ('Luồng xử lý','Tạo yêu cầu → điều phối → kỹ thuật viên nhận → trao đổi và xác minh → thông báo kết quả → đóng khi người gửi xác nhận.'),
 ('Tệp bằng chứng','Chỉ upload sau khi có ID yêu cầu mới. Hủy form không được làm tệp của lần nhập trước gắn sang yêu cầu khác.'),
 ('Điều kiện nghiệm thu','Đổi người phụ trách thông báo đúng người mới. Lỗi mạng giữ bản nháp; nội dung kỹ thuật nội bộ không gửi nhầm cho người không có quyền.')]),
 ('SHOP.B6','VM-QA-07_Ma-tran-phi-giao-hang.pdf','Đối chiếu phí giao hàng sau thay đổi địa chỉ','Vũ Ngọc Mai',[
 ('Bug liên quan','Phí giao hàng không đổi khi chuyển tỉnh nhận. Môi trường kiểm thử dùng bảng phí phiên bản V3, gói tiêu chuẩn dưới 2 kg.'),
 ('Dữ liệu kiểm tra','Giỏ VM-USB-032 x2 và VM-MSE-014 x1. Địa chỉ A thuộc Hà Nội; địa chỉ B thuộc Hải Phòng. Mã ưu đãi vận chuyển được kiểm lại sau khi đổi địa chỉ.'),
 ('Cách tái hiện','Lấy báo giá tại A, áp mã ưu đãi, đổi sang B rồi xác nhận. Ghi số tiền trước/sau và kiểm rằng server từ chối báo giá cũ.'),
 ('Kết quả mong đợi','Phí cuối cùng khớp địa chỉ B; ưu đãi chỉ giữ nếu còn hợp lệ. Không tạo đơn với phí của địa chỉ A.'),
 ('Ghi chú retest','Chạy lại khi đổi từ vùng được hỗ trợ sang vùng không hỗ trợ. Bug chưa đóng cho đến khi có bằng chứng cả giao diện và số tiền server chốt.')]),
 ('TEAM.S6','OH-POL-03_Du-thao-lich-SLA.pdf','Dự thảo lịch tính thời gian phản hồi','Phạm Quốc Bảo',[
 ('Trạng thái tài liệu','Dự thảo cần hành chính xác nhận, chưa phải chính sách SLA đã phát hành.'),
 ('Khung giờ đề xuất','Thứ hai đến thứ sáu, 08:30-12:00 và 13:00-17:30. Không tính giờ ngoài ca và ngày nghỉ được cấu hình.'),
 ('Ví dụ cần chốt','Yêu cầu gửi thứ sáu sau 18:00 bắt đầu tính lúc 08:30 thứ hai. Nếu thứ hai là ngày nghỉ, chuyển sang ca làm việc tiếp theo.'),
 ('Phân biệt hai hạn','Hạn phản hồi đầu tiên khác hạn xử lý xong. Chờ bổ sung thông tin không tự xóa trách nhiệm phản hồi.'),
 ('Vấn đề còn mở','Cách áp dụng lịch trực ngoài giờ cho sự cố toàn văn phòng và thẩm quyền thay mức ảnh hưởng sau tiếp nhận.')]),
]
manifest=[]
for ref,name,title,owner,sections in docs:
 c=canvas.Canvas(str(out/name),pagesize=(595,842));c.setTitle(title);c.setAuthor(owner)
 c.setFillColor(HexColor('#12304a'));c.rect(0,744,595,98,fill=1,stroke=0);c.setFillColor(HexColor('#ffffff'));c.setFont('ArialBold',18)
 lines=simpleSplit(title,'ArialBold',18,495);y=800
 for line in lines:c.drawString(48,y,line);y-=24
 c.setFont('Arial',9);c.drawString(48,756,f'{name.split("_")[0]}  |  Chủ tài liệu: {owner}  |  Bản làm việc 1.0')
 y=716
 for heading,body in sections:
  c.setFillColor(HexColor('#0052cc'));c.setFont('ArialBold',11);c.drawString(48,y,heading);y-=20;c.setFillColor(HexColor('#243b53'));c.setFont('Arial',10)
  for line in simpleSplit(body,'Arial',10,499):c.drawString(48,y,line);y-=15
  y-=17
 c.setFillColor(HexColor('#627d98'));c.setFont('Arial',8);c.drawString(48,34,'Tài liệu dự án hư cấu được biên soạn cho môi trường trình diễn.');c.drawRightString(547,34,'1 / 1');c.save()
 manifest.append({'ref':ref,'name':name,'mime':'application/pdf','actor':'tester'})
cases=[('SHOP.B5','VM-TC-09_Dong-gio-hang.csv','Thêm cùng biến thể hai lần','Mở hai tab và thêm VM-USB-032 ở cả hai','Chỉ một dòng với số lượng hai'),('SHOP.B7','VM-TC-12_Chong-trung-don.csv','Timeout sau xác nhận','Giữ response tạo đơn rồi bấm kiểm tra kết quả','Một mã đơn và một giao dịch ghi nhận'),('TEAM.B1','OH-TC-02_Trang-thai-kho.csv','Bàn giao thiết bị','Cấp VM-LT-028 cho nhân viên rồi tải lại kho','Thiết bị không còn ở kho'),('TEAM.B3','OH-TC-04_Thong-bao-phan-cong.csv','Đổi kỹ thuật viên','Chuyển yêu cầu từ Hoàng Nam sang Tiến Dũng','Dũng nhận đúng một thông báo và mở được yêu cầu')]
for ref,name,case,steps,expected in cases:
 with (out/name).open('w',encoding='utf-8-sig',newline='') as f:
  w=csv.writer(f);w.writerow(['Mã ca','Tình huống','Các bước','Kết quả mong đợi','Phân loại']);
  for i,(suffix,step,result,kind) in enumerate([('luồng chính',steps,expected,'Hồi quy'),('tải lại trang',steps+'; F5 trang đang mở',expected+' sau tải lại','Bền dữ liệu'),('mạng chậm',steps+'; giới hạn tốc độ mạng','Không gửi lại thao tác chưa rõ kết quả','Nhánh lỗi'),('khác tài khoản',steps+' với tài khoản ngoài phạm vi','Từ chối truy cập, không lộ dữ liệu','Phân quyền')],1):w.writerow([name.split('_')[0]+f'-{i:02}',case+' - '+suffix,step,result,kind])
 manifest.append({'ref':ref,'name':name,'mime':'text/csv','actor':'tester'})
wireframes=[('SHOP.S9','VM-UX-09_Gio-hang.png','Giỏ hàng','USB 32 GB · VM-USB-032','Chuột không dây · VM-MSE-014'),('SHOP.S12','VM-UX-12_Xac-nhan-don.png','Xác nhận đặt hàng','Địa chỉ giao: Quận Long Biên, Hà Nội','Báo giá cần kiểm tra lại khi thay đổi địa chỉ'),('TEAM.S2','OH-UX-02_Ban-giao.png','Bàn giao thiết bị','Laptop · VM-LT-028 · S/N PF28K71','Người nhận: Nguyễn Văn Phúc · Kế toán'),('TEAM.S3','OH-UX-03_Yeu-cau-ho-tro.png','Yêu cầu hỗ trợ IT','Nhóm sự cố: Kết nối mạng','Mức ảnh hưởng: Một phòng ban')]
for ref,name,title,a,b in wireframes:
 source=f'''<!doctype html><html lang="vi"><meta charset="utf-8"><style>body{{margin:0;background:#edf2f7;font:16px Arial;color:#243b53}}header{{background:#12304a;color:white;padding:24px 48px;font-weight:bold}}main{{margin:36px auto;width:760px}}h1{{font-size:28px}}section{{background:white;padding:28px;border:1px solid #d9e2ec;border-radius:10px;margin:18px 0}}label{{display:block;color:#627d98;margin-bottom:16px}}button{{background:#0052cc;color:white;padding:14px 28px;border:0;border-radius:5px}}footer{{font-size:12px;color:#627d98;margin-top:30px}}</style><header>{'VietMart' if ref.startswith('SHOP') else 'OpsHub'} · Đề xuất giao diện</header><main><h1>{html.escape(title)}</h1><section><label>Thông tin chính</label>{html.escape(a)}</section><section><label>Thông tin bổ sung</label>{html.escape(b)}</section><section><label>Lưu ý</label>Kiểm tra lại thông tin trước khi xác nhận. Khi có lỗi, giữ nguyên bản nháp để người dùng sửa.</section><button>Xác nhận</button><footer>Wireframe phục vụ trao đổi giữa sản phẩm, phát triển và kiểm thử. Chưa phải màn hình đã phát hành.</footer></main></html>'''
 (out/(name+'.html')).write_text(source,encoding='utf8');manifest.append({'ref':ref,'name':name,'mime':'image/png','actor':'linh' if ref.startswith('SHOP') else 'dung'})
(root/'attachments.json').write_text(json.dumps(manifest,ensure_ascii=False,indent=2),encoding='utf8')
print('Created eight authored PDF documents, four test matrices and four wireframe sources')
