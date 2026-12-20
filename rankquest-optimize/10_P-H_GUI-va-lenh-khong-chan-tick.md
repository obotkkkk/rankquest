# P-H. GUI và lệnh không được chặn tick (rank, quest, truyna, core)

(Đọc `00_KICKOFF.md` trước: ràng buộc cứng + format báo cáo. Mỗi bước = 1 commit riêng, build + test xanh rồi mới sang bước sau.)

- `RankGui` (mở GUI, phân trang kho rank), `ShopVipGui` (sau P-S nằm ở module `shop`, lớp `VipRankShop`/tên thực tế; hub `/shop` không chạm DB nên không cần sửa), `/rank`, `/khorank`, `/me`, `/point`, `/balance`,
  `/pay` hiện gọi nhiều `db.sync` liên tiếp trên server thread (`activeRankId`, `balanceSync`, `tickets`,
  `owned`...). Mỗi lần mở GUI = 3–5 vòng chờ thread DB, và mỗi `sync` còn lấy stack trace.
- Đổi sang mẫu: gom dữ liệu GUI trong 1 task `db.async` (1 lần chạy đọc đủ balance + active + tickets + owned),
  rồi `server.execute(...)` để dựng inventory và `openMenu`. Click phân trang dùng dữ liệu đã nạp, không query lại.
- `TruynaEvents.onKill` gọi `claimSync` ngay trong AFTER_DEATH trên server thread → đổi sang async +
  callback, GIỮ `claimDirect` nguyên tử để chống trao 2 lần.
- `/pay` (`transferSync`, `hasPlayed`) đổi sang `transferAsync` đã có sẵn trong EconomyManager.
- Lệnh admin (`give/take/set`, `adminGiveSync`...) ít gọi, có thể giữ sync nếu đổi rủi ro cao; ghi lý do.
