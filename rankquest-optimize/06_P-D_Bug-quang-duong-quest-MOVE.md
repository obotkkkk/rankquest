# P-D. Bug quãng đường quest MOVE (QuestEvents.tick)

(Đọc `00_KICKOFF.md` trước: ràng buộc cứng + format báo cáo. Mỗi bước = 1 commit riêng, build + test xanh rồi mới sang bước sau.)

- `int blocks = (int) dist` mỗi tick luôn ra 0 khi đi bộ (~0.2 block/tick) → quest di chuyển gần như
  không tăng. Tích lũy phần lẻ (double accumulator per player), chỉ cộng khi đủ số nguyên.
- Đồng thời giảm tải: không quét mọi người chơi mỗi tick nếu không cần; có thể lấy mẫu mỗi 5–10 tick
  và dùng khoảng cách tích lũy; giữ cắt teleport/portal (`dist < 16` đổi theo khoảng lấy mẫu) và
  `isPassenger()`. Dùng khóa NameKey/ServerPlayer reference thay vì `getName().getString()` mỗi tick
  nếu tránh được allocation.
- Thêm unit test cho phần tích lũy.
