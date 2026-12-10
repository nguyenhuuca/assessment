---
title: Quy trình thanh toán chuyển khoản và đối soát
audience: admin
keywords: [thanh toán, payment, donation, ủng hộ, Premium, SePay, webhook, đối soát, reconcile, UNDERPAID, chuyển khoản]
---

# Quy trình thanh toán chuyển khoản và đối soát

Người dùng ủng hộ (DONATION) hoặc mua Premium (PREMIUM) bằng chuyển khoản ngân hàng. Mỗi đơn có một mã đơn; provider (mặc định SePay) báo giao dịch về server qua webhook, server khớp giao dịch với đơn bằng mã đơn trong nội dung chuyển khoản. Job đối soát chạy mỗi ngày để bắt các giao dịch webhook bỏ sót.

```mermaid
flowchart LR
  A[Tạo đơn PENDING] --> B[Chuyển khoản kèm mã đơn]
  B --> C[Webhook provider]
  C --> D{Khớp mã đơn?}
  D -- không --> E[Giao dịch UNMATCHED]
  D -- có --> F{Đủ tiền?}
  F -- có --> G[Đơn PAID, kích hoạt Premium]
  F -- thiếu --> H[Đơn UNDERPAID]
  A --> I[Quá hạn: EXPIRED]
  J[Job đối soát hằng ngày] --> D
```

## Tạo đơn

API `POST /payments/orders`. DONATION mở cho khách (không cần đăng nhập), số tiền phải từ mức tối thiểu cấu hình (mặc định 10.000 VND). PREMIUM cần đăng nhập và chọn một gói đang bật (`/payments/plans`); giá lấy từ gói. Nếu thanh toán chưa được cấu hình thì tạo đơn trả lỗi 503, và UI ẩn nút ủng hộ (`/payments/config` trả `enabled=false`).

Đơn nhận mã gồm tiền tố (mặc định `FM`) cộng 8 ký tự ngẫu nhiên, thời hạn mặc định 24 giờ, trạng thái `PENDING`. Server trả mã QR và thông tin chuyển khoản. Màn hình QR hỏi lại trạng thái đơn theo mã (`GET /payments/orders/{code}`).

## Chuyển khoản và webhook

Người dùng chuyển khoản và phải ghi đúng mã đơn trong nội dung. Provider gọi `POST /webhooks/payments/{provider}` (địa chỉ cũ `/webhooks/sepay` vẫn dùng được). Endpoint này không dùng JWT, mỗi provider tự xác thực lời gọi. Thứ tự kiểm tra: provider không tồn tại (404), body quá lớn (413), bị provider từ chối (503, 403, 401 hoặc 400), còn lại trả 200.

Mỗi giao dịch được lưu với nguồn `WEBHOOK`. Giao dịch trùng (cùng mã tham chiếu ngân hàng và số tiền) bị bỏ qua nên không cộng tiền hai lần.

## Khớp giao dịch với đơn

Server tìm mã đơn trong mã provider trích ra hoặc trong nội dung chuyển khoản (tiền tố + 8 ký tự chữ/số, không phân biệt hoa thường).

- Tiền ra (`OUT`) hoặc số tiền không dương: `IGNORED`.
- Không tìm thấy mã, đơn không tồn tại hoặc đơn đã `CANCELLED`: `UNMATCHED`, chờ admin xử lý.
- Tìm thấy đơn: `MATCHED`, tiền được cộng vào đơn.

Đơn quá hạn (`EXPIRED`) vẫn nhận tiền nếu chưa thanh toán xong.

## Số tiền và kích hoạt Premium

- DONATION: luôn `PAID` dù số tiền nhận được là bao nhiêu (số tiền donor chọn chỉ để admin xem).
- PREMIUM: đủ hoặc hơn giá gói thì `PAID` và Premium được cộng thêm số ngày của gói, cộng dồn lên thời gian còn lại. Thiếu tiền thì `UNDERPAID`; chuyển bù thì tiền được cộng dồn.
- Nếu đơn Premium đã trả nhưng thiếu gói hoặc user, hệ thống ghi log lỗi và không cấp Premium; admin cần xử lý tay.

Khi đơn chuyển sang `PAID` hoặc `UNDERPAID`, hệ thống phát sự kiện thanh toán.

## Hết hạn đơn

Job `expire-payment-orders` chạy mặc định mỗi 15 phút, chuyển đơn `PENDING` quá hạn sang `EXPIRED`. Đơn chưa trả đồng nào, đã tạo quá 7 ngày và không có giao dịch nào gắn vào sẽ bị xóa.

## Job đối soát

Job `reconcile-payments` chạy hằng ngày lúc 00:15 giờ Việt Nam, đọc toàn bộ giao dịch của ngày hôm trước (T-1) từ API của provider. Giao dịch provider báo đã gửi webhook thì chỉ đếm; phần còn lại đi qua cùng luồng khớp đơn với nguồn `RECONCILE`. Job chỉ chạy khi feature flag `sepay_reconcile_enabled` bật và API provider đã cấu hình. Nếu API lỗi, lần chạy sau đọc lại cả ngày. Admin cũng có thể kiểm tra riêng một đơn bằng "check provider".

## Admin xử lý

Các API `/admin/payments/...` (quyền ADMIN):

- Giao dịch `UNMATCHED`: gắn vào một đơn (`link`) hoặc bỏ qua (`ignore`).
- Đơn `UNDERPAID`: `resolve`, có thể kèm cấp Premium (chỉ đơn PREMIUM).
- Đơn `PENDING` hoặc `EXPIRED`: `mark-paid` với số tiền nhập tay, hoặc `cancel`.
- Đơn `PENDING`, `EXPIRED`, `UNDERPAID`: `check-provider`.
- Gói Premium: tạo, sửa, bật/tắt.

## Trạng thái

Đơn (`PaymentOrderStatus`): `PENDING`, `PAID`, `UNDERPAID`, `EXPIRED`, `CANCELLED`, `RESOLVED`.

Loại đơn (`PaymentType`): `DONATION`, `PREMIUM`.

Khớp giao dịch (`TxMatchStatus`): `MATCHED`, `UNMATCHED`, `IGNORED`.

Nguồn giao dịch (`TxSource`): `WEBHOOK`, `RECONCILE`. Hướng tiền (`TransferDirection`): `IN`, `OUT`.

## Lỗi thường gặp

- Chuyển khoản không có hoặc sai mã đơn: giao dịch thành `UNMATCHED`; admin dùng `link` để gắn vào đúng đơn.
- Premium chưa được cấp, đơn `UNDERPAID`: người dùng chuyển thiếu; chờ chuyển bù hoặc admin `resolve`.
- Đơn đã `CANCELLED` mà nhận tiền: giao dịch thành `UNMATCHED`, cần xử lý tay.
- Tạo đơn lỗi 503: thanh toán chưa được cấu hình.
- Tạo đơn lỗi 4002: số tiền ủng hộ dưới mức tối thiểu. Lỗi 4003: gói Premium không hợp lệ hoặc đã tắt. Lỗi 401: đơn Premium cần đăng nhập.
- Đối soát không chạy: kiểm tra flag `sepay_reconcile_enabled` và trạng thái job trong màn hình Jobs.
