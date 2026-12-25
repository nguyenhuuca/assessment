---
title: Quản lý video (duyệt, hiển thị, ưu tiên, sửa, xoá)
audience: admin
keywords: [video, danh mục, category, câu chuyện, story, duyệt, PENDING, FLAGGED, PUBLISHED, visibility, FEED, COLLECTION_ONLY, HIDDEN, priority, ưu tiên, xoá, HLS]
---

# Quản lý video

## Là gì

Tab KHO VIDEO liệt kê mọi video trong hệ thống, mới nhất trước (20 video mỗi trang). Tab VIDEO BỊ BÁO CÁO là cùng bảng nhưng chỉ hiện video có trạng thái FLAGGED. Ở đây admin duyệt video, đổi chế độ hiển thị, gán danh mục, đặt ưu tiên, sửa tiêu đề/mô tả và xoá.

## Ai dùng được

Role ADMIN trở lên có permission ADMIN. Bật/tắt HLS chỉ dành cho SUPER_ADMIN. Thao tác hàng loạt (bulk) bị giới hạn tần suất (rate limit), không bấm liên tục.

## Ở đâu

Trang Quản trị, tab KHO VIDEO hoặc VIDEO BỊ BÁO CÁO. Ô tìm kiếm nhận tiêu đề, YouTube/Drive id hoặc `#id` (số id video). Menu thao tác của mỗi dòng có Sửa, Thêm vào collection, Xoá.

## Trạng thái (status)

- PENDING: chờ xử lý.
- PUBLISHED: đã đăng.
- FLAGGED: bị báo cáo, cần xem xét.

Đổi trạng thái ở cột TRẠNG THÁI. Đổi status sẽ làm mới feed và các cache liên quan ngay.

## Duyệt video đang chờ (PENDING)

Đây là cách duyệt một video đã có trong kho (khác với duyệt đề xuất video do người dùng gửi, xem tài liệu Duyệt đề xuất video).

1. Mở trang Quản trị, tab KHO VIDEO.
2. Tìm video bằng ô tìm kiếm (tiêu đề, Drive/YouTube id hoặc `#id`).
3. Ở cột TRẠNG THÁI, đổi PENDING sang PUBLISHED để đăng, hoặc giữ PENDING nếu chưa muốn đăng.
4. Kiểm tra cột hiển thị (visibility): chọn FEED nếu muốn video hiện trên feed công khai.

Video bị báo cáo (FLAGGED) nằm ở tab VIDEO BỊ BÁO CÁO; xem xong thì đổi lại PUBLISHED hoặc ẩn (HIDDEN). Video import từ Google Drive được tạo sẵn ở trạng thái PUBLISHED nên không cần bước duyệt này.

## Chế độ hiển thị (visibility)

- FEED: hiện trên feed công khai.
- COLLECTION_ONLY: không có trên feed, nhưng ai có link hoặc collection chứa video vẫn xem được (không phải riêng tư).
- HIDDEN: không phát ở đâu cả.

Video chỉ được thêm vào collection khi không bị ẩn và đã đăng.

## Danh mục (category)

Mỗi video thuộc tối đa một danh mục; video chưa gán là "Chưa phân loại" và chỉ hiện ở thẻ "Tất cả" trên trang Khám phá.

- Gán: chọn ở cột DANH MỤC của dòng video, lưu ngay. Chọn "— Chưa phân loại —" để bỏ danh mục.
- Lọc: ô "Mọi danh mục" cạnh ô tìm kiếm lọc theo một danh mục hoặc "Chưa phân loại".
- Danh sách danh mục quản lý ở tab DANH MỤC: thêm, sửa tên tiếng Việt/tiếng Anh, icon (tên Material Symbols, ví dụ `music_note`), thứ tự, và bật/tắt "Hiện trên trang Khám phá". Mã (slug) chỉ đặt lúc tạo, không đổi được.
- Ẩn danh mục: thẻ biến mất khỏi trang Khám phá, video của nó chỉ còn ở "Tất cả"; trong admin danh mục vẫn chọn được, có ghi "(đang ẩn)".
- Xoá danh mục: video của nó thành chưa phân loại, video không bị xoá. Hộp xác nhận cho biết số video bị ảnh hưởng.

## Ưu tiên, sửa, xoá

- Ưu tiên (priority): số nguyên 0 đến 9999, số càng cao càng hiện trước trên feed công khai.
- Sửa: tiêu đề bắt buộc, tối đa 200 ký tự; mô tả tối đa 2000 ký tự. Để trống mô tả thì video không có mô tả (không còn tự tạo).
- Câu chuyện (hoàn cảnh sáng tác): ô trong form Sửa, tối đa 5000 ký tự, giữ nguyên xuống dòng. Khi có nội dung, người xem thấy nút "Câu chuyện" (icon cuốn sách) ở cột nút bên phải trình phát và bấm để đọc; để trống thì nút không hiện.
- Xoá: không hoàn tác được. Có thể chọn xoá luôn file trên máy chủ và (với video Drive) xoá luôn file trên Google Drive vĩnh viễn. Nếu không xoá file Drive, lần đồng bộ Drive sau có thể thêm lại video.

## HLS

Cột HLS cho video lấy từ Drive: TẮT (NONE), ĐANG CHỜ (PENDING), ĐANG CONVERT (PROCESSING), SẴN SÀNG (READY), LỖI (ERROR). Chi tiết ở tài liệu Import video. Tắt HLS sẽ xoá các file đã convert.

### Bật hoặc tắt HLS cho một video

Chỉ tài khoản SUPER_ADMIN làm được; ADMIN thường chỉ xem được cột HLS.

1. Mở tab KHO VIDEO và tìm video (chỉ video lấy từ Google Drive mới có HLS).
2. Ở cột HLS, bật công tắc "Bật HLS streaming cho video này".
3. Trạng thái chuyển ĐANG CHỜ → ĐANG CONVERT → SẴN SÀNG. Khi SẴN SÀNG, người xem được phát bằng HLS; nếu LỖI, di chuột lên nhãn để xem lý do.
4. Muốn tắt, gạt công tắc "Tắt HLS và xoá các file đã convert".

## Thao tác hàng loạt

Chọn nhiều dòng rồi đổi trạng thái, đổi hiển thị, đặt hoặc bỏ danh mục, thêm vào collection hoặc xoá. Tối đa 100 video mỗi lần; id trùng chỉ tính một lần. Hệ thống xử lý từng video riêng, một video lỗi không ảnh hưởng video khác; kết quả báo số cập nhật, không thay đổi, bị bỏ qua, không tìm thấy. Xoá hàng loạt không bao giờ xoá file trên Drive.

## Lỗi thường gặp

- "Priority must be between 0 and 9999": nhập số ngoài khoảng.
- Tiêu đề trống hoặc quá 200 ký tự: không lưu được.
- "Story must be at most 5000 characters": câu chuyện quá dài, rút gọn lại.
- "Category slug already exists": mã danh mục đã có, chọn mã khác.
- "Category not found": danh mục vừa bị xoá ở tab khác; tải lại trang.
- Video đã xoá vẫn hiện lại sau ít phút: file Drive chưa bị xoá nên bị đồng bộ lại.
