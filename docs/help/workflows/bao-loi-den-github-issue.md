---
title: Quy trình báo lỗi đến GitHub issue
audience: admin
keywords: [báo lỗi, report, bug, GitHub issue, label, autopilot, webhook, thông báo, REPORT_CLOSED, enhancement]
---

# Quy trình báo lỗi đến GitHub issue

Báo cáo trong ứng dụng được chuyển thành GitHub issue. Chức năng này dành cho vai trò CONTRIBUTOR, ADMIN và SUPER_ADMIN (API `/admin/reports`). Khi issue được đóng trên GitHub, webhook cập nhật trạng thái và người báo nhận thông báo.

```mermaid
flowchart LR
  A[Gửi báo cáo] --> B[Lưu báo cáo, FAILED/pending]
  B --> C[Gọi GitHub tạo issue + label]
  C -- thành công --> D[CREATED, lưu số issue]
  C -- lỗi --> E[FAILED, có thể retry]
  D --> F[Webhook GitHub: closed/reopened]
  F --> G[Lưu trạng thái, thông báo REPORT_CLOSED]
```

## Gửi báo cáo

`POST /admin/reports` với loại (`BUG`, `ENHANCEMENT`, `ISSUE`), tiêu đề, mô tả và ngữ cảnh trang. Giới hạn: tiêu đề 1 đến 120 ký tự, mô tả 1 đến 5000 ký tự, tối đa 5 báo cáo mỗi giờ. Tiêu đề và ngữ cảnh không được chứa ký tự điều khiển. Ngữ cảnh gồm tên trang, đường dẫn (phải bắt đầu bằng `/`, tối đa 300 ký tự), phiên bản app, user agent và độ rộng màn hình.

Báo cáo được lưu trước (trạng thái `FAILED`, lỗi `pending`), rồi mới gọi GitHub.

## Label tự động

Label luôn có nhãn loại: `bug` (BUG), `enhancement` (ENHANCEMENT), `report` (ISSUE). Nếu báo cáo được tính là autopilot thì thêm `autopilot`, và tùy lựa chọn thêm `autopilot:auto` hoặc `autopilot:auto-merge` (`ReportAutoLabel`: `AUTO`, `AUTO_MERGE`).

Quy tắc: SUPER_ADMIN được dùng mọi label; người khác cần quyền autopilot tương ứng, nếu không bị từ chối (403). ADMIN và CONTRIBUTOR dùng chung giới hạn 10 báo cáo autopilot mỗi 24 giờ; vượt giới hạn thì issue vẫn được tạo nhưng không có label autopilot.

## Tạo issue trên GitHub

Server gọi GitHub tạo issue với tiêu đề, nội dung và label ở trên. Nội dung issue không chứa email, tên hay id của người báo. Thành công: trạng thái `CREATED`, lưu số issue, đường dẫn issue và danh sách label. GitHub lỗi: trạng thái `FAILED` kèm mã lỗi, không ném lỗi ra ngoài.

Báo cáo `FAILED` có thể gửi lại bằng `POST /admin/reports/{id}/retry` (người báo hoặc SUPER_ADMIN, tối đa 5 lần mỗi giờ). Báo cáo đã `CREATED` thì retry trả 409.

## Webhook trạng thái issue

GitHub gọi `POST /webhooks/github`. Endpoint không dùng JWT, tin cậy dựa vào chữ ký HMAC. Thứ tự kiểm tra: 503 (webhook chưa cấu hình), 413 (body quá lớn), 401 (chữ ký sai hoặc thiếu), 400 (payload sai), 204.

Chỉ sự kiện `issues` với hành động `closed` hoặc `reopened` của đúng repo của dự án mới được áp dụng; các sự kiện khác bị bỏ qua. Trạng thái (`OPEN` hoặc `CLOSED`) và lý do (`completed`, `not_planned`, `duplicate`, `reopened`) được lưu vào báo cáo. Cập nhật cũ hơn dữ liệu đã lưu bị coi là cũ (stale) và không ghi đè.

## Thông báo cho người báo

Khi webhook đóng một issue (`CLOSED`) và áp dụng thành công, người báo nhận thông báo loại `REPORT_CLOSED` (kèm tiêu đề báo cáo và lý do nếu có). Người báo đã bị khóa tài khoản (`DEACTIVATED`) thì không nhận. Danh sách báo cáo (`GET /admin/reports`) hiển thị trạng thái issue từ webhook, hoặc hỏi GitHub nếu chưa có.

## Trạng thái

Báo cáo (`ReportStatus`): `CREATED`, `FAILED`.

Loại (`ReportType`): `BUG`, `ENHANCEMENT`, `ISSUE`. Label tự động (`ReportAutoLabel`): `AUTO`, `AUTO_MERGE`.

Issue lưu từ webhook (`GitHubIssueState`): `OPEN`, `CLOSED`. Khi hỏi GitHub, danh sách còn có thể hiện `UNKNOWN`.

## Lỗi thường gặp

- Báo cáo `FAILED`: GitHub lỗi hoặc chưa cấu hình; dùng retry sau khi khắc phục.
- Lỗi 403 khi gửi: dùng label autopilot mà tài khoản không có quyền.
- Lỗi 400: tiêu đề, mô tả hoặc ngữ cảnh không hợp lệ (quá dài, rỗng, ký tự điều khiển).
- Đóng issue nhưng không có thông báo: webhook chưa cấu hình, chữ ký sai, issue thuộc repo khác, hoặc báo cáo không ở trạng thái `CREATED`.
- Trạng thái issue hiện `UNKNOWN`: không lấy được trạng thái từ GitHub.
