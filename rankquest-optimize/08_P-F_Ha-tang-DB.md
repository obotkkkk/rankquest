# P-F. Hạ tầng DB (core, DatabaseManager)

(Đọc `00_KICKOFF.md` trước: ràng buộc cứng + format báo cáo. Mỗi bước = 1 commit riêng, build + test xanh rồi mới sang bước sau.)

- Không gọi `findServerThreadCaller()` (lấy stack trace) ở đường nóng; chỉ gọi khi thật sự sắp warn.
- Xem xét tăng `cache_size` hợp lý (vd. -8000) — ĐO trước khi đổi, không đoán.
- Với các `db.sync` còn lại trên server thread ở lệnh (`/point`, `/balance`, `/quest`, `/rank`, mở GUI):
  đổi sang `*Async` + callback `server.execute` nếu thay đổi nhỏ và an toàn; nếu một lệnh bắt buộc
  đồng bộ thì giữ, ghi vào báo cáo kèm lý do (không sửa bừa).
- Thêm lệnh admin/log đo nhẹ: `/rq admin perf` hiển thị `pendingTasks`, thời gian task DB chậm nhất,
  số lần sync trên server thread (nếu thêm lệnh thì phải theo CommandRegistry, text 100% tiếng Việt).
