---
title: Xem video trên feed
audience: all
keywords: [xem video, feed, player, HLS, chất lượng, tắt tiếng, vuốt, swipe, tua, lượt xem, phát video]
---

# Xem video trên feed

## Là gì

Trang chủ hiển thị video dạng dọc (tỉ lệ 9:16), mỗi lần một video. Video tự phát khi hiện ra và tự chuyển sang video kế tiếp khi phát hết.

## Ai dùng được

Khách và người đã đăng nhập đều xem được. Chỉ người đã đăng nhập mới có lịch sử xem và xem tiếp từ chỗ đang dở.

## Ở đâu trong giao diện

**Trang chủ** (đường dẫn `/feed`). Mỗi video có tên người chia sẻ, danh mục, tiêu đề, mô tả, thời gian "đã phát / tổng" và thanh tiến độ ở đáy. Cột nút bên phải gồm thích/không thích, bình luận, lưu, chia sẻ, mũi tên lên/xuống và bộ đếm vị trí (ví dụ 3/20).

## Các bước điều khiển

1. **Chuyển video:** vuốt lên/xuống hoặc trái/phải (điện thoại), cuộn chuột, phím mũi tên, hoặc bấm mũi tên **Video trước** / **Video tiếp theo**.
2. **Tạm dừng / phát:** bấm vào video.
3. **Bật/tắt tiếng:** bấm nút loa (**Bật tiếng** / **Tắt tiếng**). Video bắt đầu ở trạng thái tắt tiếng.
4. **Tua:** bấm vào thanh tiến độ ở đáy video.
5. **Đọc mô tả:** bấm vào mô tả (**xem thêm**) để mở rộng.

## HLS và chất lượng

Một số video có bản **HLS**: video được tải từng đoạn nhỏ nên bắt đầu phát nhanh hơn. Trình duyệt tự dùng HLS khi có; nếu HLS lỗi, app tự chuyển sang phát bản thường và giữ nguyên vị trí đang xem.

Trong player không có nút chọn chất lượng. Chất lượng mặc định (**Tự động**, **1080p**, **4K**) chọn ở **Cài đặt > Phát video**.

## Giới hạn và quy tắc

- Một lượt xem chỉ được tính sau khi bạn thực sự phát khoảng 3 giây (tua, tab ẩn hoặc video không hiển thị không tính). Cùng một người xem lại trong khoảng 30 phút chỉ tính một lần.
- App tải trước hai video kế tiếp (trừ video HLS) để chuyển mượt.
- Mỗi video có link riêng dạng `/v/<id>`; mở link đó sẽ phát đúng video.
- Video bị ẩn hoặc không tồn tại: app hiện feed bình thường, không báo lỗi.

## Câu hỏi thường gặp

**Video không có tiếng?** Bấm nút loa để **Bật tiếng**.

**Báo "Chưa có video nào"?** Hiện chưa có video trong danh sách; thử tải lại trang.

**"Không tải được video"?** Kiểm tra mạng rồi tải lại.

**Muốn xoá video của mình?** Chỉ video riêng tư do chính bạn chia sẻ mới có nút **Xóa**.
