---
title: Quy trình đăng nhập bằng magic link
audience: all
keywords: [đăng nhập, login, magic link, email, JWT, MFA, OTP, đăng xuất, logout, phiên đăng nhập, tài khoản mới]
---

# Quy trình đăng nhập bằng magic link

Funny Movies đăng nhập không cần mật khẩu: bạn nhập email, nhận một link trong hộp thư, mở link là vào được. Nếu tài khoản bật MFA, bạn nhập thêm mã OTP từ ứng dụng authenticator. Email chưa có tài khoản sẽ được tự tạo tài khoản khi mở link lần đầu.

```mermaid
flowchart LR
  A[Nhập email] --> B[Server gửi email chứa link]
  B --> C[Mở link]
  C --> D{Tài khoản bật MFA?}
  D -- không --> E[Nhận JWT, đã đăng nhập]
  D -- có --> F[Nhập mã OTP]
  F --> E
  E --> G[Đăng xuất: xóa JWT trên trình duyệt]
```

## Nhập email

Ở form đăng nhập, nhập email. Ứng dụng gọi `POST /user/join` (tối đa 5 lần mỗi phút). Email phải hợp lệ, nếu không sẽ báo lỗi. Bước này chỉ gửi link, chưa tạo tài khoản, và phản hồi luôn cho biết link đã được gửi.

Ngoài magic link, form có thể có thêm tab đăng nhập bằng mật khẩu nếu tính năng này đang bật và tài khoản đã đặt mật khẩu trong phần cài đặt.

## Email chứa link

Server tạo một token ngẫu nhiên dùng một lần, hết hạn sau 24 giờ, rồi gửi email kèm link dạng `/join?token=...` theo ngôn ngữ của người nhận. Mỗi lần nhập email sẽ tạo một link mới. Nếu không thấy email, kiểm tra thư mục spam rồi yêu cầu gửi lại.

## Mở link

Trang `/join` lấy token trên link và gọi `GET /user/verify-magic?token=...`. Link chỉ dùng được khi token còn chờ (`PENDING`) và chưa hết hạn. Sau khi dùng, token chuyển sang `USED` nên mở lại cùng link sẽ lỗi.

- Email đã có tài khoản: đăng nhập vào tài khoản đó. Tài khoản bị khóa (`DEACTIVATED`) bị từ chối (403).
- Email mới: tài khoản được tạo ngay và đăng nhập luôn.

## JWT

Khi đăng nhập thành công, server trả một JWT. Trình duyệt lưu JWT và gửi kèm mọi yêu cầu sau đó trong header `Authorization`. JWT chứa vai trò và quyền của tài khoản. `GET /user/me` trả thông tin người dùng hiện tại, gồm trạng thái MFA và Premium.

Khi đổi hoặc xóa mật khẩu, mọi phiên khác bị thu hồi và bạn nhận JWT mới. Phiên bị thu hồi nhận lỗi 401 `TOKEN_REVOKED`; ứng dụng tự xóa JWT và đưa bạn về trạng thái chưa đăng nhập.

## MFA

Nếu tài khoản đã bật MFA, mở link không trả JWT ngay mà trả `MFA_REQUIRED` kèm mã phiên tạm. Nhập mã OTP từ ứng dụng authenticator; ứng dụng gọi `POST /user/mfa/verify`. Phiên tạm hết hạn sau 5 phút, và nhập sai OTP 5 lần thì phiên bị hủy, phải mở lại link hoặc đăng nhập lại.

Bật MFA trong cài đặt tài khoản: quét mã QR (`/user/mfa/setup`), nhập OTP để xác nhận (`/user/mfa/enable`). Tắt MFA cần nhập OTP hiện tại (`/user/mfa/disable`).

## Đăng xuất

Đăng xuất xóa JWT và thông tin người dùng khỏi trình duyệt. Hệ thống không có API refresh token: khi JWT không còn hợp lệ, bạn đăng nhập lại bằng magic link.

## Trạng thái

Token magic link (`Status`): `PENDING`, `USED`, `EXPIRED`. Tài khoản (`UserStatus`): `ACTIVE`, `DEACTIVATED`.

Kết quả bước đăng nhập (trường `action`): `INVITED_SEND` khi đã gửi link, `MFA_REQUIRED` khi cần nhập OTP.

## Lỗi thường gặp

- Link báo không hợp lệ: link đã dùng, quá 24 giờ, hoặc sai token; yêu cầu gửi link mới.
- Không nhận được email: kiểm tra spam, kiểm tra đúng địa chỉ email, thử gửi lại sau ít phút.
- Gửi link quá nhiều lần: bị giới hạn 5 lần mỗi phút.
- Tài khoản bị khóa (403): liên hệ quản trị viên.
- Báo mã OTP sai: kiểm tra đồng hồ điện thoại; sai 5 lần thì phải đăng nhập lại.
- Bị đăng xuất bất ngờ (`TOKEN_REVOKED`): mật khẩu đã được đổi hoặc xóa ở phiên khác; đăng nhập lại.
