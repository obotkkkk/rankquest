# P-C. Gộp ghi DB (QuestManager.addProgress, TopStats.add/addColumn, QuestEvents)

(Đọc `00_KICKOFF.md` trước: ràng buộc cứng + format báo cáo. Mỗi bước = 1 commit riêng, build + test xanh rồi mới sang bước sau.)

- Hiện mỗi block đào/kill/crop/cá = 1 task `db.async` riêng (đào 1 block sinh 2 task MINE + FARMING,
  mỗi task SELECT + UPDATE + commit). Hàng đợi `rankquest-db` là executor đơn luồng không giới hạn.
- Thêm bộ đệm trong RAM (ConcurrentHashMap<NameKey, delta>) cho TOP stats và quest progress, flush mỗi
  5–10 giây (gộp thành 1 task DB, 1 transaction, `addBatch`). Flush ngay khi: người chơi DISCONNECT,
  SERVER_STOPPING (trước khi `database.close()`), và trước khi mở GUI /quest /top của chính người đó.
- Quest hoàn thành vẫn phải nhận thưởng đúng 1 lần (idempotency key cũ), thông báo HUD không chậm quá
  ~1 giây sau khi đạt mục tiêu (với MINE/KILL có thể flush sớm khi tiến độ có khả năng chạm required).
- Crash giữa 2 lần flush chỉ được mất tối đa vài giây tiến độ thống kê, TUYỆT ĐỐI không mất/trùng Point.
  Ghi rõ giới hạn này trong báo cáo.
- Thêm giới hạn/đo cho hàng đợi: log cảnh báo khi `pendingTasks()` vượt ngưỡng (vd. 500), và không
  để task tiến độ vô hạn (coalesce theo (player, type, target)).
