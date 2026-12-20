# P-B. RankManager không được sync trên server thread (RankManager, AbilityTicker, Nametag, ChatPrefix)

(Đọc `00_KICKOFF.md` trước: ràng buộc cứng + format báo cáo. Mỗi bước = 1 commit riêng, build + test xanh rồi mới sang bước sau.)

- `activePrefix()`, `abilitiesFor()`, `perksFor()` khi cache miss đang gọi `activeRankId()` → `db.sync`.
  Đường này nằm trong tick (AbilityTicker mỗi 20 tick, Nametag mỗi 40 tick) và trong chat.
- Đổi sang: preload bất đồng bộ khi JOIN (`db.async` → điền prefix/perks/abilities vào cache cùng lúc).
  Ở đường nóng chỉ đọc cache; miss thì trả giá trị an toàn (rỗng/NONE), đồng thời xếp 1 task nạp
  (có cờ chống nạp trùng) và lần sau có kết quả. KHÔNG db.sync ở đường nóng.
- `trimCaches()` đang `clear()` cả map → mọi người chơi cùng miss. Thay bằng giới hạn kích thước theo
  người chơi online (xóa khi DISCONNECT đã có `forget`) hoặc LRU nhỏ; không clear cả map.
- Cache đồng nhất cho cả `CustomRank` (hiện `abilitiesFor` bỏ qua custom rank — kiểm tra có chủ ý không,
  nếu là bug thì sửa và ghi rõ).
- `invalidate(name)` khi đổi rank phải nạp lại bất đồng bộ để Nametag/ability cập nhật ngay.
- `AbilityTicker`: không tạo `MobEffectInstance` + `addEffect` mới mỗi giây nếu effect hiện tại còn
  đủ thời gian (ví dụ còn > 1/2 duration); dùng instance tĩnh cho cấu hình ability nếu an toàn.
- ChatPrefix: lấy prefix từ cache, không chạm DB.
