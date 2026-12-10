---
title: Duyệt đề xuất video
audience: admin
keywords: [đề xuất, suggestion, duyệt, từ chối, approve, reject, reopen, mở lại, import, PENDING, APPROVED, REJECTED]
---

# Duyệt đề xuất video

## Là gì

Người dùng gửi link video đề xuất; admin duyệt hoặc từ chối ở tab ĐỀ XUẤT. Khi duyệt, hệ thống tạo ngay một import job (chạy ngay, hiển thị FEED) để tải video về. Người đề xuất nhận thông báo kết quả.

## Ai dùng được

ADMIN có permission ADMIN. Việc duyệt cần tính năng import đang bật; nếu import tắt, duyệt báo "Import đang tắt".

## Ở đâu

Trang Quản trị, tab ĐỀ XUẤT. Số đỏ cạnh tên tab là số đề xuất đang chờ duyệt. Bộ lọc: CHỜ DUYỆT, ĐÃ DUYỆT, BỊ TỪ CHỐI, ĐÃ LÊN (đã duyệt và video đã vào app). Mỗi trang tối đa 50 mục (mặc định 20).

## Các bước duyệt

1. Mở tab ĐỀ XUẤT, lọc CHỜ DUYỆT.
2. Bấm Duyệt trên dòng. Có thể nhập tiêu đề thay thế (tối đa 200 ký tự), để trống thì dùng tiêu đề gốc.
3. Xem import job #id được tạo ở tab NHẬP VIDEO.

## Các bước từ chối

Bấm Từ chối và chọn lý do: DUPLICATE (trùng lặp), INAPPROPRIATE (không phù hợp), LOW_QUALITY (chất lượng thấp), COPYRIGHT (bản quyền) hoặc OTHER (khác). Ghi chú tối đa 300 ký tự; lý do OTHER bắt buộc có ghi chú. Lý do được gửi tới người đề xuất.

## Mở lại (reopen)

Đưa một đề xuất về CHỜ DUYỆT và xoá quyết định cũ. Làm được với đề xuất BỊ TỪ CHỐI, hoặc đề xuất ĐÃ DUYỆT mà import job đã FAILED hoặc CANCELLED. Không mở lại được đề xuất đang chờ duyệt, hay đã duyệt mà import đang chạy hoặc đã xong. Người dùng có thể xin xem lại đề xuất bị từ chối tối đa 2 lần; dòng hiện "Yêu cầu review lại n/2".

## Thao tác hàng loạt

Chọn nhiều dòng rồi Duyệt hoặc Từ chối cùng lúc, tối đa 100 đề xuất mỗi lần. Duyệt hàng loạt tạo một import cho mỗi đề xuất. Từ chối hàng loạt dùng chung một lý do và ghi chú.

## Trạng thái

PENDING, APPROVED, REJECTED. Chỉ đề xuất PENDING mới duyệt hoặc từ chối được.

## Lỗi thường gặp

- "Đề xuất này đã được xử lý": admin khác đã duyệt hoặc từ chối trước.
- "Đã có đề xuất đang chờ hoặc import đang chạy cho liên kết này": link trùng.
- "Import đang tắt": cần bật tính năng import trên server trước khi duyệt.
- Lý do OTHER mà thiếu ghi chú: không từ chối được.
