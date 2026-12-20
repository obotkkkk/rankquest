# P-A. TOP không được chặn tick (TopModule, TopStats)

(Đọc `00_KICKOFF.md` trước: ràng buộc cứng + format báo cáo. Mỗi bước = 1 commit riêng, build + test xanh rồi mới sang bước sau.)

- `TopModule.tick()` hiện gọi `refresh()` ngay trên server thread: `TopStats.top()` dùng `db.sync` cho
  từng category, `syncRanks()` còn gọi `stats().holder/setHolder`, `grantTopRank/revokeTopRank`,
  và `awardDaily()` cũng chạy trên tick.
- Chuyển toàn bộ truy vấn sang 1 task `db.async` duy nhất: đọc top của mọi category + holder trong 1 lần,
  tính diff trên thread DB, ghi kết quả vào CACHE (volatile/immutable snapshot), rồi `server.execute(...)`
  chỉ để broadcast và áp rank cần chạm vào thế giới.
- Chỉ kiểm tra `now - lastRefresh` và ngày mới mỗi 20 tick (không phải mỗi tick); cache chuỗi ngày,
  không gọi `LocalDate.now(ZONE).toString()` mỗi tick.
- `awardDaily` giữ nguyên idempotency (`stats().awarded(...)` + key `category:day:pos`), tránh trao trùng
  khi restart.
