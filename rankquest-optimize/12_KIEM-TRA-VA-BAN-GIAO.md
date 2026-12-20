# KIỂM TRA & BÀN GIAO

(Đọc `00_KICKOFF.md` trước.)

- Giữ toàn bộ test cũ xanh (ApiSurfaceTest, MigrationCompatTest, LegacyModuleSimulationTest, taixiu,
  thachdau, EconomyTest...). Thêm test mới cho: preload/cache rank, gộp progress (không mất, không trùng
  thưởng), tích lũy MOVE, TOP refresh async + awardDaily idempotent.
- Test module shop (P-S): `ShopRegistry`, hub 3 ô, `/shop` mở hub, `/shopvip` mở thẳng GUI bán rank, mua rank vẫn exactly-once.
- Test crash-safety: kill giữa 2 lần flush → khởi động lại không trùng thưởng, Point đúng.
- Chạy lại kịch bản tải của Bước 0 và so sánh baseline: MSPT p99, số lần `db.sync` trên server thread
  (mục tiêu: 0 ở tick/chat/join), `pendingTasks` đỉnh. Thêm `/shop` và `/shopvip` vào kịch bản mở GUI.
- Tăng `version.txt` (CHANGELOG ghi từng thay đổi + số đo thật), cập nhật README/docs nếu hành vi có đổi
  (bug MOVE, giới hạn flush, module `shop`, lệnh `/shop` và `/shopvip` mới).
