---
title: Trợ lý AI cho quản trị (thống kê, re-index)
audience: admin
keywords: [trợ lý AI, AI chat, thống kê, analytics, doanh thu, user mới, job lỗi, embedding, re-index, feature flag, ngân sách]
---

# Trợ lý AI cho quản trị

## Là gì

Trợ lý video (khung chat AI) ngoài việc gợi ý video còn trả lời câu hỏi thống kê cho admin bằng ngôn ngữ tự nhiên, ví dụ "User mới 7 ngày qua", "Doanh thu tháng này", "Job lỗi 24h qua". Trợ lý tự gọi các công cụ thống kê chỉ đọc trên dữ liệu thật, không sửa dữ liệu nào.

## Ai dùng được

Câu hỏi thống kê chỉ mở cho role ADMIN và SUPER_ADMIN, và khi tính năng thống kê đang bật trên server. Người dùng thường chỉ dùng phần gợi ý video. Admin không bị giới hạn lượt hỏi mỗi ngày (hiện "Không giới hạn lượt"). Re-index cần role ADMIN cùng permission ADMIN.

## Ở đâu

Mở nút "Mở trợ lý video" trong app. Với admin, ô chat có sẵn các gợi ý nhanh: User mới 7 ngày qua, Doanh thu tháng này, Job lỗi 24h qua. Khi trợ lý đang lấy dữ liệu sẽ hiện "Đang lấy số liệu…".

## Các nhóm câu hỏi được hỗ trợ

- Người dùng: đăng ký mới theo ngày/tuần/tháng, tổng theo role và trạng thái, Premium đang hiệu lực.
- Người dùng hoạt động: số người đăng nhập có xem, reaction hoặc bình luận trong kỳ.
- Doanh thu: tiền đã thanh toán (VND) và số đơn theo loại DONATION hoặc PREMIUM.
- Đơn hàng: số đơn theo loại và trạng thái, giao dịch chưa khớp.
- Top video: theo viewers, watch_time, likes, comments hoặc views_all_time (tối đa 20 video, mặc định 10).
- Video: video mới thêm, tổng theo status, visibility, HLS và dung lượng.
- Job: số lần chạy theo SUCCESS, FAILED, SKIPPED và lỗi gần nhất.
- Báo lỗi: số báo cáo theo loại, trạng thái, auto label (chỉ số lượng, không có tiêu đề).
- Kiểm duyệt bình luận: số bình luận theo trạng thái và lý do gỡ.
- Chi phí AI chat: số tin nhắn, token, chi phí USD, số người dùng.

## Giới hạn

- Khoảng thời gian tối đa 366 ngày, mặc định 30 ngày gần nhất, theo giờ Việt Nam.
- Số lượt xem theo kỳ chỉ tính từ lịch sử xem của người đăng nhập, không có khách ẩn danh.
- Mỗi câu trả lời gọi tối đa 4 công cụ trong tối đa 3 vòng.
- Tin nhắn tối đa 2000 ký tự; trợ lý nhớ 6 tin gần nhất.
- Mỗi người chỉ có một câu trả lời đang chạy; hỏi tiếp khi chưa xong báo "Câu trả lời trước vẫn đang được xử lý".
- Chỉ trả lời được các nhóm câu hỏi ở trên; báo cáo lỗi chỉ có số lượng, không có tiêu đề.

## Feature flag và công tắc

Trợ lý AI chat được bật theo feature flag `ai_video_chat_enabled` cho từng nhóm người dùng; người ngoài nhóm thấy "Tính năng này chưa khả dụng cho tài khoản của bạn". Ngoài ra có công tắc tổng trong cấu hình server và hạn mức chi phí hằng tháng (mặc định 10 USD); chạm hạn mức hoặc tắt công tắc thì mọi người thấy "Trợ lý tạm thời không khả dụng".

## Re-index embedding

Gợi ý video dựa trên embedding của từng video. Job ai-chat-embedding-sync (mặc định tắt, 30 phút một lần khi bật) mỗi lượt xử lý tối đa 50 video mới hoặc đã đổi. Khi cần tạo lại, gọi API `POST /admin/ai-chat/reindex`: không kèm gì thì xoá embedding của toàn bộ video và dựng lại nền; kèm `videoId` thì chỉ làm một video. API trả về số video được xếp hàng, giới hạn 5 lần mỗi khoảng rate limit. Hiện chưa có nút re-index trên giao diện. Cần API key OpenAI đã cấu hình, nếu không số xếp hàng là 0.

## Lỗi thường gặp

- "Bạn thao tác quá nhanh": đã chạm rate limit, đợi một chút.
- "Trợ lý đang gặp sự cố" hoặc "phản hồi quá lâu": lỗi từ nhà cung cấp AI hoặc quá thời gian, thử lại.
- Số liệu lệch với màn hình khác: kiểm tra khoảng ngày; trợ lý dùng ngày theo giờ Việt Nam và bao gồm cả ngày cuối.
