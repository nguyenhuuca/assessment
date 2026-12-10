---
title: Thanh toán và đối soát (ủng hộ, Premium)
audience: admin
keywords: [thanh toán, đối soát, đơn hàng, order, Premium, ủng hộ, donation, UNDERPAID, giao dịch chưa khớp, unmatched, webhook, reconcile]
---

# Thanh toán và đối soát

## Là gì

Tab ỦNG HỘ quản lý các đơn hàng chuyển khoản ngân hàng: ủng hộ (DONATION) và gói Premium (PREMIUM). Mỗi đơn có một mã riêng; người dùng ghi mã vào nội dung chuyển khoản. Tiền về được nhận qua webhook của cổng thanh toán, và một job đối soát bù những giao dịch bị lỡ. Admin xử lý các trường hợp ngoại lệ ở đây.

## Ai dùng được

ADMIN có permission ADMIN. Mọi thao tác trong tab này (xem, xử lý, sửa gói Premium) cùng một mức quyền đó.

## Ở đâu

Trang Quản trị, tab ỦNG HỘ, gồm: thẻ tổng quan, bảng Đơn hàng, bảng Chuyển khoản chưa khớp, bảng Gói Premium.

## Thẻ tổng quan

Ủng hộ (tổng), Ủng hộ (30 ngày), Premium (tổng), Premium (30 ngày), Đơn đang chờ, Đơn thiếu tiền, Chuyển khoản chưa khớp.

## Trạng thái đơn hàng

- PENDING (Đang chờ): đã hiện QR, chưa có tiền.
- PAID (Đã thanh toán): đủ tiền. Ủng hộ luôn PAID dù số tiền bao nhiêu; Premium cần số tiền đã nhận bằng hoặc hơn giá gói, khi đó cộng thêm thời hạn Premium cho người mua (cộng dồn vào phần còn lại).
- UNDERPAID (Thiếu tiền): Premium nhận ít hơn giá; cần admin xử lý.
- EXPIRED (Hết hạn): quá hạn mà chưa có tiền. Mặc định đơn hết hạn sau 24 giờ.
- CANCELLED (Đã huỷ).
- RESOLVED (Đã xử lý): đơn thiếu tiền đã được admin giải quyết.

Bộ lọc theo loại và trạng thái; ô tìm theo mã đơn, tên người ủng hộ, lời nhắn.

## Xử lý đơn hàng

- Xác nhận đã thanh toán (đơn PENDING hoặc EXPIRED): dùng khi tiền đã có trong sao kê nhưng không có webhook. Nhập số tiền đã nhận (số nguyên lớn hơn 0); áp dụng quy tắc như bình thường (đủ thì PAID, thiếu thì UNDERPAID).
- Kiểm tra cổng thanh toán (đơn PENDING, EXPIRED hoặc UNDERPAID): hỏi cổng xem có giao dịch mang mã đơn không và ghi nhận giao dịch mới tìm thấy. Báo lỗi nếu cổng chưa cấu hình hoặc không phản hồi.
- Xử lý đơn thiếu tiền (UNDERPAID): chọn "Vẫn cấp Premium" hoặc "Chỉ ghi nhận là ủng hộ". Cấp Premium chỉ áp dụng cho đơn PREMIUM.
- Huỷ đơn (PENDING hoặc EXPIRED): chuyển khoản mang mã đó đến sau sẽ không tự ghi nhận mà nằm ở mục chưa khớp.

## Chuyển khoản chưa khớp (UNMATCHED)

Là tiền vào không khớp đơn nào (sai mã, thiếu mã...). Hai cách xử lý: "Gắn vào đơn" bằng cách nhập mã đơn (không gắn được vào đơn đã huỷ, và chỉ gắn khi giao dịch còn chưa khớp), hoặc "Bỏ qua" cho khoản không thuộc đơn nào, ví dụ giao dịch Gửi thử của cổng; khoản bỏ qua biến khỏi danh sách nhưng dữ liệu vẫn lưu. Trạng thái giao dịch: MATCHED, UNMATCHED, IGNORED.

## Gói Premium

Thêm, sửa và bật/tắt bán gói. Mã gói: 3 đến 32 ký tự A-Z, 0-9, dấu gạch dưới, không trùng. Tên tối đa 100 ký tự. Giá (VND) và số ngày phải lớn hơn 0. Có cột thứ tự hiển thị.

## Đối soát tự động

Job reconcile-payments chạy mỗi ngày lúc 00:15 (giờ Việt Nam) để lấy lại giao dịch ngày hôm trước, job expire-payment-orders chuyển đơn quá hạn sang EXPIRED mỗi 15 phút. Xem thêm tài liệu Job định kỳ.

## Lỗi thường gặp

- "Chưa có giao dịch nào mang mã ..." khi kiểm tra cổng: tiền chưa về hoặc khách ghi sai mã; xem mục chưa khớp.
- Xác nhận thủ công báo đơn không còn mở: đơn đã PAID, UNDERPAID, RESOLVED hoặc CANCELLED.
- Xử lý đơn báo không phải thiếu tiền: chỉ đơn UNDERPAID mới xử lý được.
