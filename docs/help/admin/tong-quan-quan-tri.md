---
title: Tổng quan trang Quản trị
audience: admin
keywords: [admin, quản trị, vai trò, role, permission, quyền, SUPER_ADMIN, CONTRIBUTOR, tab, thống kê]
---

# Tổng quan trang Quản trị

## Là gì

Trang Quản trị (đường dẫn `/admin`) là nơi ADMIN và SUPER_ADMIN quản lý nội dung và vận hành app: video, tài khoản, bình luận, đề xuất video, import, đồng bộ Drive, tác vụ định kỳ và ủng hộ/thanh toán. Đầu trang có các thẻ thống kê: TỔNG VIDEO, TỔNG DUNG LƯỢNG, CHỜ DUYỆT, TRẠNG THÁI AN TOÀN (số video bị báo cáo), BÌNH LUẬN ĐÃ GỠ và NGƯỜI DÙNG. Nút LÀM MỚI lấy lại dữ liệu của tab đang mở cùng các thẻ thống kê.

## Các tab

Thứ tự tab: KHO VIDEO, TÀI KHOẢN, VIDEO BỊ BÁO CÁO, BÌNH LUẬN, ĐỀ XUẤT, NHẬP VIDEO, ĐỒNG BỘ DRIVE, TÁC VỤ ĐỊNH KỲ, ỦNG HỘ. Tab đang mở nằm trên URL (`/admin/<tab>`), nên có thể gửi link tab cho admin khác. Trên màn hình hẹp, hàng tab thu thành một menu chọn. Tab ĐỀ XUẤT có số đỏ khi còn đề xuất chờ duyệt.

## Vai trò (role)

Có 4 role, từ thấp đến cao: USER, CONTRIBUTOR, ADMIN, SUPER_ADMIN.
- USER: người dùng thường, không có quyền quản trị.
- CONTRIBUTOR: tài khoản chỉ để gửi báo lỗi (tạo GitHub issue), mặc định không có permission bit nào.
- ADMIN: dùng được trang Quản trị.
- SUPER_ADMIN: role cao nhất, chỉ có đúng một tài khoản; làm được mọi việc của ADMIN và thêm các thao tác nhạy cảm.

Role cao hơn kế thừa quyền của role thấp hơn.

## Permission

Mỗi tài khoản có các permission bit: READ, WRITE, EXEC, DELETE, ADMIN, cùng hai bit autopilot là AUTOPILOT_AUTO_MERGE và AUTOPILOT_AUTO. Tài khoản ADMIN và SUPER_ADMIN mặc định có đủ năm bit đầu; USER và CONTRIBUTOR mặc định không có bit nào. Hầu hết thao tác ghi trong trang Quản trị đòi hỏi vừa role ADMIN vừa bit ADMIN. Hai bit autopilot chỉ SUPER_ADMIN cấp được, và chỉ cho CONTRIBUTOR hoặc ADMIN.

## Việc chỉ SUPER_ADMIN làm được

- Force sync file từ Google Drive (tab ĐỒNG BỘ DRIVE).
- Bật/tắt HLS cho một video (cột HLS ở KHO VIDEO).
- Sửa cron, bật/tắt và chạy ngay tác vụ định kỳ.
- Tắt MFA của tài khoản khác.
- Đổi permission autopilot.

ADMIN vẫn xem được các màn hình này nhưng ở chế độ chỉ đọc.

## Lỗi thường gặp

- Thấy nút bị khoá hoặc báo "Chỉ SUPER_ADMIN ...": thao tác đó dành riêng cho SUPER_ADMIN.
- Vừa được đổi role hoặc permission mà bị đăng xuất: bình thường, phiên cũ bị thu hồi và phải đăng nhập lại.
- Không vào được `/admin`: tài khoản chưa phải ADMIN hoặc thiếu bit ADMIN; nhờ SUPER_ADMIN kiểm tra ở tab TÀI KHOẢN.
