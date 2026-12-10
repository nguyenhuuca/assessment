---
title: Quản lý tài khoản
audience: admin
keywords: [tài khoản, account, role, vai trò, permission, quyền, MFA, xoá tài khoản, CONTRIBUTOR, ADMIN, autopilot]
---

# Quản lý tài khoản

## Là gì

Tab TÀI KHOẢN liệt kê người dùng (20 mỗi trang, theo id tăng dần) với email, vai trò, quyền, MFA và ngày tham gia. Admin đổi vai trò, đổi quyền, tắt MFA và xoá tài khoản ở đây.

## Ai dùng được

ADMIN trở lên có permission ADMIN. Quy tắc chung: chỉ quản lý được tài khoản có role thấp hơn role của mình, và chỉ gán được role thấp hơn role của mình. Không đổi hay xoá được chính mình. Vì vậy ADMIN chỉ gán được USER hoặc CONTRIBUTOR; chỉ SUPER_ADMIN nâng người khác lên ADMIN.

## Tìm kiếm

Ô "Tìm theo email" lọc tài khoản theo email, không phân biệt hoa thường, tối đa 100 ký tự.

## Đổi vai trò

Chọn role ở cột VAI TRÒ. Có nút nhanh "Nâng lên CONTRIBUTOR" và "Hạ xuống USER". Khi cấp ADMIN có hộp xác nhận liệt kê những việc tài khoản đó sẽ làm được. Đổi role đặt lại permission về mặc định của role mới (ADMIN có đủ năm bit, USER và CONTRIBUTOR không có), nhưng giữ bit autopilot khi chuyển giữa CONTRIBUTOR và ADMIN và bỏ bit autopilot khi xuống USER.

## Đổi permission

Bấm các ô quyền ở cột QUYỀN để bật/tắt (READ, WRITE, EXEC, DELETE, ADMIN). Cột AUTOPILOT có Auto-merge và Full auto: chỉ SUPER_ADMIN đổi được và chỉ áp dụng cho CONTRIBUTOR hoặc ADMIN. Người dùng bị đổi role hoặc quyền sẽ bị đăng xuất khỏi mọi thiết bị và phải đăng nhập lại.

## Tắt MFA và xoá tài khoản

- Tắt MFA: chỉ SUPER_ADMIN, và chỉ khi tài khoản đang bật MFA. Khoá xác thực bị xoá, người dùng bị đăng xuất và phải thiết lập lại MFA.
- Xoá tài khoản: không hoàn tác được.

## Thao tác hàng loạt

Chọn nhiều tài khoản rồi đổi role, cấp hoặc thu hồi một permission, hoặc xoá. Tối đa 100 tài khoản mỗi lần; mỗi tài khoản được kiểm tra riêng nên có thể có tài khoản bị bỏ qua kèm lý do.

## Trạng thái

Role: USER, CONTRIBUTOR, ADMIN, SUPER_ADMIN. Trạng thái tài khoản: ACTIVE, DEACTIVATED.

## Lỗi thường gặp

- "Không thể đổi tài khoản của chính mình".
- "Tài khoản không thấp hơn vai trò của bạn": đang cố sửa admin ngang hoặc cao hơn.
- "Vai trò vượt quá quyền cấp của bạn".
- "Chỉ SUPER_ADMIN đổi được quyền autopilot".
- "Quyền autopilot chỉ áp dụng cho tài khoản CONTRIBUTOR và ADMIN".
