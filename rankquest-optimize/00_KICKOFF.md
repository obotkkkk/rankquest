

# MỤC TIÊU
Làm server MƯỢT hơn: không còn spike MSPT / đứng hình tick do mod, hàng đợi DB không phình,
ít packet và allocation thừa trên đường nóng. KHÔNG thêm tính năng, KHÔNG đổi hành vi nhìn thấy
được (trừ các bug đã liệt kê dưới đây VÀ mục P-S: tách module shop, đổi lệnh /shop, /shopvip).

# RÀNG BUỘC CỨNG (vi phạm = fail)
- Không đổi version env (Minecraft 1.21.11, Loom, Fabric API...). Không thêm dependency ngoài (module Gradle nội bộ `shop` của P-S không tính là dependency ngoài).
- Giữ nguyên luật I1–I13 trong SPEC.md: đặc biệt I7 (không trao thưởng trùng), I8 (không mất dữ liệu
  khi crash), I9 (không query DB trên server thread), I13 (khóa người chơi = NameKey, không dùng UUID).
- Mọi thay đổi Point vẫn đi qua EconomyManager với idempotency key cũ. Không sửa logic tiền của
  taixiu/thachdau (exactly-once, recovery).
- Không phá backward-compat: API surface của core (ApiSurfaceTest, api-surface-v*.txt) phải giữ nguyên;
  nếu cần thêm API thì CHỈ thêm, không xóa/đổi chữ ký. Không đổi schema migration cũ; cần cột/bảng mới
  thì thêm migration mới (additive).
- Mỗi thay đổi phải có test hoặc số đo trước/sau. Không báo PASS nếu chưa chạy lệnh thật.
- Build bằng GitHub Codespace (JDK 25), xem KICKOFF.md mục 3. Máy local Debian chỉ có JDK 21, không build được.

# FORMAT BÁO CÁO MỖI MỤC
```
MỤC <P-S, P-A..P-I>: PASS|FAIL
Đã làm:
File chính:
Build: <lệnh> -> <kết quả thật>
Test đã chạy: <tên> -> PASS/FAIL
Số đo trước/sau: <MSPT, pendingTasks, số db.sync trên server thread> (hoặc "chưa đo được" + lý do)
Rủi ro / giới hạn:
Bước tiếp theo:
```

# DỪNG VÀ HỎI KHI
- Cần dependency mới, đổi version, hoặc đổi API public của core.
- Cần đổi schema theo cách không additive.
- Một tối ưu buộc phải đánh đổi tính đúng đắn của tiền/thưởng.
- P-S: `/shop` đã tồn tại với chức năng khác, hoặc việc tách shop buộc phải đổi logic mua rank/tiền.

# CÁCH DÙNG BỘ FILE NÀY
Làm lần lượt từng file theo số thứ tự: 01 (đo baseline) → 02 (P-S: tách module shop) → 03..11 (các mục tối ưu P-A..P-I) → 12 (kiểm tra & bàn giao).
Mỗi file là một bước độc lập: build + test xanh và báo cáo đúng format ở trên rồi mới sang file kế tiếp.
Luôn tuân thủ các ràng buộc cứng ở file này.
