# BƯỚC 0 — ĐO TRƯỚC KHI SỬA (bắt buộc)

(Đọc `00_KICKOFF.md` trước: mục tiêu, ràng buộc, format báo cáo.)

1. `gradle build` xanh làm baseline, lưu số test pass.
2. Chạy `gradle runServer`, bật rcon, giả lập tải (nhiều người chơi/bot: đào block, kill, di chuyển, chat,
   mở /quest /rank /top). Ghi lại: MSPT trung bình và p99 (`/tick query` hoặc spark nếu dùng được),
   `db.pendingTasks()` cao nhất, số dòng log `db.sync() duoc goi tren server thread tai ...` theo từng
   `class#method`. Lập bảng baseline. Nếu không đo được thì nói rõ trong báo cáo, không bịa số.
