---
title: Import video (YouTube, Facebook, Drive sync, HLS)
audience: admin
keywords: [import, nhập video, YouTube, Facebook, Google Drive, Drive sync, force sync, HLS, transcode, job, orphan]
---

# Import video

## Là gì

Có hai đường đưa video vào app. Một là tab NHẬP VIDEO: dán URL YouTube hoặc Facebook, server tải về, upload lên Google Drive, rồi tác vụ định kỳ sync-drive-videos đưa video lên app. Hai là tab ĐỒNG BỘ DRIVE: xem file trong thư mục Drive so với dữ liệu trong DB và ép đồng bộ lại. Với video Drive có thể bật HLS để phát theo từng đoạn.

## Ai dùng được

ADMIN có permission ADMIN tạo, chạy ngay, huỷ, thử lại import. Xem tab ĐỒNG BỘ DRIVE thì ADMIN được; bấm Force sync chỉ SUPER_ADMIN. Bật/tắt HLS chỉ SUPER_ADMIN.

## Tạo import

Tab NHẬP VIDEO, ô URL: mỗi dòng một URL, tuỳ chọn thêm `| Tiêu đề`. Nút "Lấy tiêu đề" xem trước tiêu đề của URL.
- URL phải là https và thuộc YouTube hoặc Facebook.
- Tối đa 20 dòng mỗi lần (mặc định cấu hình).
- Chọn Tải ngay hoặc Hẹn giờ: giờ hẹn theo GMT+7, phải ở tương lai, tối đa 30 ngày, phút chia hết cho 5.
- Hiển thị: FEED hoặc Collection only. Không import thẳng vào HIDDEN.
- Mỗi URL chỉ có một import đang hoạt động; trùng sẽ báo DUPLICATE_ACTIVE.

## Trạng thái import

PENDING (chờ), DOWNLOADING (đang tải), UPLOADING (đang upload lên Drive), DONE (hoàn tất), FAILED (thất bại), CANCELLED (đã huỷ). Sau DONE, video hiện "Chờ đồng bộ (≤15 phút)" cho tới khi job sync đưa lên app, rồi thành "Đã lên app".
- Chạy ngay: chỉ với job PENDING.
- Huỷ: job PENDING, DOWNLOADING hoặc UPLOADING.
- Thử lại: chỉ job FAILED hoặc CANCELLED; job được đặt lại về PENDING.
- Hàng loạt: huỷ hoặc thử lại, tối đa 100 job mỗi lần.

## Giới hạn mặc định

Mặc định 1 import chạy cùng lúc, file tối đa 1 GB, thời gian tải tối đa 30 phút, cần ổ đĩa còn trống tối thiểu khoảng 2 GB. Tính năng import có thể đang tắt trên server; lúc đó tạo import báo "Import đang tắt".

## Lỗi import thường gặp

INVALID_URL (URL không hợp lệ), UNSUPPORTED_URL (nguồn không hỗ trợ), LOGIN_REQUIRED (video riêng tư hoặc cần đăng nhập), TOO_LARGE (quá lớn hoặc quá dài), TIMEOUT, DISK_LOW (server hết chỗ trống), DRIVE_NOT_CONFIGURED, DRIVE_AUTH_FAILED, DRIVE_UPLOAD_FAILED, INTERRUPTED (bị gián đoạn do server khởi động lại; thử lại được), NOT_INSTALLED (server thiếu công cụ tải).

## Đồng bộ Drive (Drive sync)

Bảng liệt kê file trong thư mục Drive với trạng thái: SYNCED, MISSING_LOCAL (thiếu file trên server), MISSING_DB (chưa có trong DB), MISSING_BOTH, SIZE_MISMATCH (khác dung lượng), SYNCING (đang đồng bộ). Lọc theo thời gian tạo (1 giờ, 12 giờ, 24 giờ, 7 ngày, 30 ngày, Tất cả, Tuỳ chọn). Mục ORPHANS là video có trong DB nhưng không còn trên Drive; chỉ xem được khi chọn "Tất cả".

## Force sync

SUPER_ADMIN chọn file rồi bấm FORCE_SYNC: tối đa 50 file mỗi lần, mỗi lúc chỉ một lượt chạy. File đã SYNCED sẽ bị thay bản local và cập nhật tiêu đề theo tên trên Drive. Trạng thái từng file: QUEUED, DOWNLOADING, SAVING, DONE, FAILED, SKIPPED_BUSY (file đang được tiến trình khác dùng, bị bỏ qua).

## HLS

Trạng thái: NONE (tắt), PENDING, PROCESSING, READY, ERROR. SUPER_ADMIN bật HLS cho video Drive: từ NONE hoặc ERROR chuyển sang PENDING, worker convert bằng FFmpeg (mặc định tối đa 10 phút mỗi video). Mã lỗi ERROR: SOURCE_MISSING, FFMPEG_NOT_FOUND, UNSUPPORTED_CODEC, DISK_FULL, TIMEOUT, FFMPEG_FAILED, OUTPUT_MISSING. Video không phải từ Drive không bật được HLS.
