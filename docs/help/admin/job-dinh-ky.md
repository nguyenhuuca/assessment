---
title: Job định kỳ (scheduled jobs)
audience: admin
keywords: [job, tác vụ định kỳ, cron, scheduled, chạy ngay, lịch sử, backup, sync drive, SUCCESS, FAILED, SKIPPED]
---

# Job định kỳ

## Là gì

Tab TÁC VỤ ĐỊNH KỲ liệt kê các job nền của server (đồng bộ Drive, backup DB, đối soát thanh toán...). Mỗi job có cron, múi giờ, trạng thái bật/tắt, lần chạy tới và lần chạy gần nhất. Lịch lưu trong DB nên sửa trên giao diện có hiệu lực ngay và còn nguyên sau khi server khởi động lại.

## Ai dùng được

ADMIN có permission ADMIN chỉ xem danh sách, xem lịch sử và xem trước lịch chạy. Chỉ SUPER_ADMIN sửa cron, bật/tắt và bấm "Chạy ngay"; với ADMIN màn hình hiện "Chỉ SUPER_ADMIN được sửa tác vụ định kỳ".

## Danh sách job và lịch mặc định

- make-poem: 10:45 hằng ngày (giờ Việt Nam). Đã tắt việc tạo mô tả (từ 2026-12-13), job chạy nhưng không làm gì.
- log-stats: ghi thống kê cache, mỗi 5 phút.
- sync-drive-videos: đồng bộ video mới từ Google Drive, mỗi 15 phút.
- notification-digest: gửi email tổng hợp thông báo, mỗi 15 phút.
- notification-retention: dọn thông báo đã đọc cũ, 03:30 hằng ngày.
- cleanup-old-videos: không làm gì (no-op), mặc định tắt.
- expire-payment-orders: chuyển đơn quá hạn sang EXPIRED, mỗi 15 phút.
- reconcile-payments: đối soát giao dịch hôm trước, 00:15 hằng ngày.
- db-backup-daily (03:00 hằng ngày, giữ 7), db-backup-weekly (03:30 Chủ nhật, giữ 4), db-backup-monthly (04:00 ngày 1, giữ 12): backup DB lên Google Drive.
- ai-chat-embedding-sync: tạo embedding cho video mới/đổi cho trợ lý AI, mỗi 30 phút, mặc định tắt.

Đây là giá trị khởi tạo; lịch thực tế xem trên màn hình vì SUPER_ADMIN có thể đã sửa.

## Sửa cron

Bấm biểu tượng sửa ở cột Cron. Cron có 6 trường: giây phút giờ ngày tháng thứ. Trường giây phải là một số 0-59 (không dùng `*` hay `*/n`), nên mỗi job chạy tối đa 1 lần mỗi phút. Cron tối đa 64 ký tự. Trình sửa hiện các lần chạy tới để kiểm tra trước khi Lưu (xem trước tối đa 10 lần). Múi giờ phải là tên hợp lệ như Asia/Ho_Chi_Minh; để trống thì dùng múi giờ máy chủ.

## Bật/tắt và Chạy ngay

Công tắc Bật/TẮT dừng hoặc lên lịch lại job. "Chạy ngay" chạy job một lần ngay lập tức, nhưng nếu job đang chạy thì bị từ chối. Mỗi job chỉ chạy một bản tại một thời điểm; nếu đến giờ mà bản trước chưa xong thì lần đó ghi là SKIPPED. Chạy ngay giới hạn 5 lần mỗi khoảng rate limit.

## Lịch sử chạy

Bấm biểu tượng lịch sử để xem các lần chạy gần nhất (mặc định 20, hệ thống giữ tối đa 100 lần mỗi job). Cột: Bắt đầu, Kích hoạt, Kết quả, Thời lượng, Lỗi. Kích hoạt: SCHEDULE (Theo lịch) hoặc MANUAL (Chạy tay). Kết quả: SUCCESS (Thành công), FAILED (Thất bại), SKIPPED (Bỏ qua). Thông báo lỗi được cắt còn 500 ký tự.

## Lỗi thường gặp

- "Cron không hợp lệ": sai số trường hoặc cú pháp.
- "Trường giây phải là một số (0-59)": đã dùng `*` ở trường giây.
- "Cron này không bao giờ chạy": ngày không tồn tại (ví dụ 30 tháng 2).
- Job FAILED: xem cột Lỗi; job backup và sync Drive báo lỗi khi Google Drive từ chối hoặc không kết nối được.
