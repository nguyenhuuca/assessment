---
title: Báo lỗi và GitHub issue
audience: admin
keywords: [báo lỗi, report, GitHub, issue, label, autopilot, auto-merge, bug, enhancement, retry, thử lại]
---

# Báo lỗi và GitHub issue

## Là gì

Màn hình Báo lỗi cho phép gửi báo cáo lỗi, đề xuất cải tiến hoặc vấn đề. Mỗi báo cáo được lưu trong DB rồi tạo thành một issue trên GitHub kèm label. Khi issue được đóng hoặc mở lại trên GitHub, trạng thái hiển thị trong danh sách được cập nhật.

## Ai dùng được

Role CONTRIBUTOR trở lên (CONTRIBUTOR, ADMIN, SUPER_ADMIN). Repository GitHub là public: không đưa mật khẩu, token hay dữ liệu cá nhân vào nội dung; tên và email người báo không được gửi lên GitHub.

## Ở đâu

Màn hình Báo lỗi có hai tab: "Báo cáo gần đây" (danh sách) và "Báo cáo mới" (form). Cột danh sách: Issue, Autopilot, Loại, Tiêu đề, Người báo, Trạng thái, Ngày tạo, Thao tác.

## Gửi báo cáo

1. Chọn Loại: BUG (Lỗi), ENHANCEMENT (Cải tiến) hoặc ISSUE (Vấn đề).
2. Nhập Tiêu đề (tối đa 120 ký tự, không chứa ký tự điều khiển) và Mô tả (tối đa 5000 ký tự).
3. Chọn Màn hình liên quan; ngữ cảnh trang (trang, đường dẫn, phiên bản app, trình duyệt, độ rộng màn hình) được đính kèm tự động.
4. Tuỳ chọn Autopilot: Không, Auto-merge hoặc Full auto.
5. Bấm "Gửi báo cáo".

Giới hạn: 5 báo cáo mới mỗi giờ; xem danh sách 60 lần mỗi khoảng rate limit.

## Label trên GitHub

Label loại: BUG thành `bug`, ENHANCEMENT thành `enhancement`, ISSUE thành `report`. Nếu báo cáo được tính là autopilot thì thêm label `autopilot`, và tuỳ lựa chọn thêm `autopilot:auto` hoặc `autopilot:auto-merge`.

## Quy tắc Autopilot

SUPER_ADMIN dùng mọi label. Người khác cần được SUPER_ADMIN cấp bit AUTOPILOT_AUTO (cho Full auto) hoặc AUTOPILOT_AUTO_MERGE (cho Auto-merge); thiếu bit thì gửi bị từ chối. ADMIN và CONTRIBUTOR dùng chung hạn mức 10 báo cáo autopilot trong 24 giờ; hết hạn mức thì issue vẫn tạo nhưng không có label autopilot ("Hôm nay đã hết hạn mức Autopilot").

## Trạng thái

Báo cáo: CREATED (đã tạo issue) hoặc FAILED (đã lưu nhưng chưa tạo được issue). Issue: OPEN (Đang mở), CLOSED (Đã đóng), UNKNOWN (Không rõ, chưa lấy được từ GitHub). Lý do đóng hiển thị: Đã xong, Không làm, Trùng lặp, Mở lại.

## Thử lại (retry)

Báo cáo FAILED có nút "Thử lại" để tạo lại issue. Chỉ người báo hoặc SUPER_ADMIN được thử lại; báo cáo đã CREATED không thử lại được. Khi thử lại, label autopilot theo quyền hiện tại của người bấm.

## Lỗi thường gặp

- "GitHub chưa được cấu hình": nhờ chủ sở hữu thiết lập rồi thử lại.
- "GitHub phản hồi quá chậm" hoặc "Không kết nối được tới GitHub": báo cáo vẫn được lưu ở trạng thái FAILED, bấm Thử lại sau ít phút.
- Tiêu đề trống hoặc quá 120 ký tự, mô tả trống hoặc quá 5000 ký tự: form bị từ chối.
- Bị từ chối khi chọn Autopilot: tài khoản chưa được cấp bit autopilot.
