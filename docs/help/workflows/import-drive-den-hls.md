---
title: Quy trình import video từ Drive đến HLS
audience: admin
keywords: [Drive, Google Drive, sync, import, video, thumbnail, HLS, transcode, ffmpeg, duyệt video, phát video]
---

# Quy trình import video từ Drive đến HLS

Video nằm trong một thư mục Google Drive được tải về cache trên server, tạo bản ghi video kèm thumbnail, admin kiểm soát hiển thị, rồi (tùy chọn) chuyển sang HLS để phát theo từng đoạn.

```mermaid
flowchart LR
  A[Thư mục Drive] --> B[Sync: tải file về cache]
  B --> C[Tạo video + thumbnail]
  C --> D[Admin kiểm soát status/visibility]
  D --> E[Bật HLS: PENDING]
  E --> F[Transcode: PROCESSING]
  F --> G[READY: phát HLS]
  F --> H[ERROR + mã lỗi]
```

## Drive sync

Có hai đường vào:

- Job `sync-drive-videos` (mặc định mỗi 15 phút) quét thư mục Drive và tải các file tạo trong vòng 60 phút gần nhất.
- Màn hình Drive sync (`/admin/drive-sync`): `GET /files` liệt kê file trong thư mục (lọc theo thời gian tạo), `POST /runs` chạy force sync cho các file chọn (chỉ SUPER_ADMIN, tối đa 5 lần mỗi phút, mỗi lần có giới hạn số file), `GET /runs/current` xem tiến độ.

Mỗi lần chỉ một run đang chạy; bấm lần hai nhận lỗi 409 `SYNC_RUNNING`. File không thuộc thư mục video bị từ chối (`NOT_IN_FOLDER`).

## Tạo video và thumbnail

Sau khi tải xong file (lưu dạng `.full` trong cache), server tạo thumbnail JPG bằng ffmpeg rồi tạo bản ghi video nếu chưa có bản ghi cho file đó. Tiêu đề lấy từ tên file; mô tả (một đoạn thơ) do AI sinh, nếu AI lỗi thì video vẫn được lưu. Video mới có `status = PUBLISHED`, `hlsStatus = NONE`; `visibility` lấy từ job import mới nhất của file, mặc định `FEED`.

Nếu file được tải lại và đã có bản HLS (`READY` hoặc `ERROR`), HLS tự được xếp hàng làm lại (`PENDING`) vì bản cũ làm từ dữ liệu cũ.

## Duyệt và hiển thị

Video mới đã ở trạng thái `PUBLISHED`. Admin điều chỉnh ở màn hình quản lý video: đổi status (`PUBLISHED`, `PENDING`, `FLAGGED`), visibility (`FEED`, `COLLECTION_ONLY`, `HIDDEN`), priority (0 đến 9999) và chi tiết. Mỗi thay đổi làm mới cache feed.

## Bật HLS

`PUT /admin/videos/{id}/hls` (chỉ SUPER_ADMIN, chỉ video Drive) chuyển `hlsStatus` từ `NONE` hoặc `ERROR` sang `PENDING` và đánh thức worker. `DELETE /admin/videos/{id}/hls` tắt HLS: về `NONE` và xóa thư mục HLS.

## Transcode

Worker chạy từng job một. Nó kiểm tra file nguồn, dùng ffprobe xem codec có hỗ trợ không, kiểm tra dung lượng đĩa trống (dư tối thiểu theo cấu hình, mặc định 1 GiB cộng kích thước file), rồi cắt thành các đoạn HLS bằng ffmpeg với thời gian tối đa mặc định 10 phút. Trạng thái đi `PENDING` rồi `PROCESSING`. File đang bị khóa bởi lần tải khác thì job ở lại `PENDING`. Worker cũng quét hàng đợi mỗi 5 phút; khi khởi động lại, job đang `PROCESSING` dở được đặt về hàng đợi.

## Phát

Khi xong, `hlsStatus = READY` và cache feed, playlist được làm mới. Video được phát bằng HLS khi `READY`, status `PUBLISHED`, visibility không phải `HIDDEN` và feature flag `hls_streaming_enabled` đang bật. Nếu không thì phát theo đường streaming thông thường.

## Trạng thái

HLS (`HlsStatus`): `NONE`, `PENDING`, `PROCESSING`, `READY`, `ERROR`.

Mã lỗi HLS (`HlsErrorCode`): `SOURCE_MISSING`, `FFMPEG_NOT_FOUND`, `UNSUPPORTED_CODEC`, `DISK_FULL`, `TIMEOUT`, `FFMPEG_FAILED`, `OUTPUT_MISSING`.

Video (`VideoStatus`): `PUBLISHED`, `PENDING`, `FLAGGED`. Hiển thị (`VideoVisibility`): `FEED`, `COLLECTION_ONLY`, `HIDDEN`.

Mục trong một run sync (`DriveSyncItemStatus`): `QUEUED`, `DOWNLOADING`, `SAVING`, `DONE`, `FAILED`, `SKIPPED_BUSY`. Trạng thái file so với cache (`DriveSyncState`): `SYNCED`, `MISSING_LOCAL`, `MISSING_DB`, `MISSING_BOTH`, `SIZE_MISMATCH`, `SYNCING`.

## Lỗi thường gặp

- `UNSUPPORTED_CODEC`: codec của video không được hỗ trợ để chuyển HLS.
- `DISK_FULL`: đĩa không đủ chỗ trống; giải phóng dung lượng rồi bật HLS lại.
- `SOURCE_MISSING`: file nguồn không còn trong cache; chạy lại Drive sync cho file đó.
- `TIMEOUT`, `FFMPEG_FAILED`, `OUTPUT_MISSING`, `FFMPEG_NOT_FOUND`: lỗi ffmpeg; thử bật HLS lại, nếu lặp lại cần kiểm tra server.
- Mục sync `SKIPPED_BUSY`: file đang được xử lý bởi tiến trình khác; chạy lại sau.
- Mục sync `FAILED` kèm mã `DISK_FULL`, `DRIVE_ERROR`, `DB_ERROR` hoặc `INTERNAL`.
- Lỗi 502 `DRIVE_UNAVAILABLE` khi liệt kê thư mục: không gọi được Google Drive.
- HLS `READY` nhưng không phát HLS: kiểm tra flag `hls_streaming_enabled`, status và visibility của video.
