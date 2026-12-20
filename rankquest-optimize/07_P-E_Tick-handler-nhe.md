# P-E. Tick handler nhẹ (TruynaGui, QuestHud, RankQuestQuest, DuelBars, ThachDau, Taixiu)

(Đọc `00_KICKOFF.md` trước: ràng buộc cứng + format báo cáo. Mỗi bước = 1 commit riêng, build + test xanh rồi mới sang bước sau.)

- `TruynaGui.tick()` được gọi MỖI tick (comment nói mỗi giây): thêm `% 20`.
- `RankQuestQuest` tick: chỉ kiểm tra "sang ngày mới" mỗi 20 tick; `expireFor` mỗi 60 giây hiện gửi 1 task
  DB cho từng người chơi → gộp thành 1 task xử lý danh sách người online.
- `QuestHud.update`: không gọi `setName`/`setProgress` nếu nội dung không đổi; throttle tối đa
  ~4 lần/giây/thanh khi đang đào liên tục.
- `DuelBars` / `ThachDauModule.watchGameModes`: chỉ chạy khi có trận ACTIVE (đã có), dùng map tên→ServerPlayer
  thay vì quét tuyến tính; tránh tạo `String[]`/`NameKey.of` mỗi tick.
- Taixiu `BossbarRenderer`: đã chỉ gửi khi đổi frame — xác nhận bằng test, không cần sửa nếu đúng.
