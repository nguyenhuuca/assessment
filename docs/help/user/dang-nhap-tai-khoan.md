---
title: Đăng nhập và tài khoản
audience: all
keywords: [đăng nhập, magic link, mật khẩu, password, MFA, TOTP, xác thực hai lớp, xoá tài khoản, hồ sơ]
---

# Đăng nhập và tài khoản

## Là gì

Funny Movies đăng nhập không cần mật khẩu: app gửi một **magic link** tới email của bạn. Bạn có thể đặt thêm mật khẩu và bật **MFA** (xác thực hai lớp bằng mã TOTP) để tăng bảo mật.

## Ai dùng được

Ai có email đều dùng được. Email chưa có tài khoản sẽ tự động được tạo tài khoản khi bạn mở link lần đầu. Khách chưa đăng nhập vẫn xem được video nhưng không thích, bình luận hay lưu được.

## Ở đâu trong giao diện

- Ô **Nhập email của bạn** và nút **Đăng nhập** ở góc trên bên phải.
- Biểu tượng chìa khoá (**Đăng nhập bằng mật khẩu**) cạnh nút Đăng nhập, chỉ hiện khi tính năng mật khẩu đang bật.
- **Hồ sơ** (modal) có ba tab: **Thông tin**, **Cài đặt MFA**, **Đăng nhập**. Cũng mở được từ **Cài đặt**.

## Các bước đăng nhập bằng magic link

1. Nhập email, bấm **Đăng nhập**.
2. Khi thấy "Hãy kiểm tra hộp thư của bạn!", mở email và bấm link.
3. Link đưa bạn về app và đăng nhập ngay.

Link có hiệu lực 24 giờ và chỉ dùng được một lần. Nếu link hết hạn hoặc đã dùng, app báo "Xác thực link đăng nhập thất bại"; hãy yêu cầu link mới.

## Đăng nhập bằng mật khẩu

1. Bấm biểu tượng chìa khoá, nhập email và **Mật khẩu**.
2. Quên mật khẩu: bấm **Quên mật khẩu? Gửi link đăng nhập**, rồi bấm **Đăng nhập** để nhận link.

Đặt hoặc đổi mật khẩu ở **Hồ sơ > Đăng nhập** (nút **Đặt mật khẩu** / **Đổi mật khẩu**). Quy tắc mật khẩu:

- Ít nhất 10 ký tự, tối đa 72 byte.
- Không chứa phần tên của email.
- Không thuộc danh sách mật khẩu quá phổ biến.

Sau khi đặt hoặc đổi mật khẩu, các thiết bị khác bị đăng xuất. Bấm **Gỡ mật khẩu** (cần mật khẩu hiện tại) để chỉ đăng nhập bằng link.

Nhập sai mật khẩu 5 lần thì tài khoản bị khoá 15 phút. Lỗi chung là "Email hoặc mật khẩu không đúng".

## MFA (xác thực hai lớp)

Bật ở **Hồ sơ > Cài đặt MFA** hoặc **Cài đặt > Thiết lập MFA**:

1. Bấm **Thiết lập MFA**, quét mã QR bằng ứng dụng xác thực (Google Authenticator, Authy...).
2. Nhập mã 6 chữ số vào **Mã xác minh**, bấm **Bật MFA**.

Khi đã bật, mỗi lần đăng nhập app hỏi "Nhập mã xác thực gồm 6 chữ số". Để tắt: nhập mã hiện tại và bấm **Tắt MFA**.

## Đăng xuất và xoá tài khoản

Đăng xuất bằng nút **Đăng xuất**. Xoá tài khoản ở **Cài đặt > Vùng nguy hiểm > Xóa tài khoản**:

1. Nếu đã bật MFA, nhập mã 6 chữ số; nếu không, gõ lại đúng địa chỉ email của bạn.
2. Bấm **Xóa tài khoản của tôi**.

Việc xoá không thể hoàn tác: tài khoản bị vô hiệu hoá, dữ liệu cá nhân được ẩn danh hoá, lịch sử xem bị xoá và bạn bị đăng xuất.

## Câu hỏi thường gặp

**Không thấy email?** Kiểm tra thư rác; thử lại sau ít phút. Yêu cầu link quá nhiều lần liên tiếp sẽ bị giới hạn ("Bạn thử quá nhiều lần").

**"Phiên đăng nhập đã hết hiệu lực"?** Đăng nhập lại.

**Không thấy biểu tượng chìa khoá?** Đăng nhập bằng mật khẩu chưa được bật ("Đăng nhập bằng mật khẩu hiện chưa được bật"); dùng magic link.
