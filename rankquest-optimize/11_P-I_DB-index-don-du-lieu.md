# P-I. DB: index, dọn dữ liệu, thread dùng chung (core, taixiu)

(Đọc `00_KICKOFF.md` trước: ràng buộc cứng + format báo cáo. Mỗi bước = 1 commit riêng, build + test xanh rồi mới sang bước sau.)

- `TopStats.top()` chạy `ORDER BY kills/blocks_mined/breeds/crops/fish/balance DESC` nhưng KHÔNG có index
  trên các cột này (chỉ có `idx_balance_updated` trên `updated_at`) → quét toàn bảng + sort mỗi lần refresh.
  ĐO trên DB lớn (vd. 50k người chơi giả lập) trước; nếu đáng kể thì thêm migration MỚI (v9, additive) tạo index
  cho các cột đó (vd. `(kills DESC, player_name)`). Lưu ý index trên cột hay UPDATE làm ghi chậm hơn —
  chỉ hợp lý khi đã gộp ghi theo lô (P-C).
- `transactions`, `economy_history`, `admin_audit_logs` không bao giờ bị dọn → phình vô hạn. CẢNH BÁO:
  `transactions.idempotency_key` là chốt chống trao thưởng trùng (quest/top/taixiu/thachdau recovery), nên
  TUYỆT ĐỐI không xóa hàng có idempotency key còn cần. Chỉ đề xuất retention cho `economy_history` và
  `admin_audit_logs` (vd. > 180 ngày, xóa theo lô nhỏ trong task async), còn `transactions` thì để nguyên
  hoặc báo cáo phương án lưu trữ cho tôi duyệt trước.
- `DENIED_AUDIT_LAST` (map throttle audit DENIED) không bao giờ dọn → thêm dọn khi quá lớn.
- Taixiu `WebhookOutboxWorker` poll mỗi 2 giây qua `db.async` trên CÙNG thread DB dùng chung, và `engine.advance()`
  chạy mỗi giây. Kiểm tra: nếu webhook tắt hoặc outbox rỗng thì không xếp task poll (hoặc poll thưa dần khi
  rảnh, đánh thức ngay khi có sự kiện mới). Không đổi logic tiền/idempotency của taixiu.
- `ConfigManager.isBotName/isAdminName` và `TopConfig.get()` là `synchronized` nhưng bị gọi ở đường nóng từ
  nhiều thread (server + DB) → đổi sang snapshot bất biến `volatile` (đọc không lock), thay snapshot khi reload.
