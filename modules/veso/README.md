# RankQuest Vé Số (`rankquest-veso`)

Vé số cào hằng ngày cho server RankQuest: mua vé bằng Point, cào 7 ô và đối chiếu với
7 vật phẩm mục tiêu của ngày. Yêu cầu RankQuest Core, Fabric Loader, Fabric API,
Minecraft 1.21.11 và Java 21+.

Cài `rankquest-core-<version>.jar` và `rankquest-veso-<version>.jar` vào thư mục
`mods/` của server. Build từ gốc repo: `./gradlew :rankquest-veso:build`.

## Cách chơi

- `/veso` mở GUI mua vé; `/veso info` xem dãy mục tiêu và số dư.
- Giá 1 vé: **20 Point** (cấu hình `ticket_price`), cộng thẳng vào **quỹ máy chủ**.
- Mỗi vé có **7 ô ẩn**; 7 vật phẩm này được sinh ngay lúc mua và lưu SQLite nên không
  thể cào lại để đổi kết quả.
- Chuột phải vào vé để mở GUI cào 6×9: hàng trên (slot 10..16) là 7 vật phẩm mục tiêu,
  hàng dưới (slot 28..34) là 7 ô chưa cào, nút **Mở hết & Nhận thưởng** ở slot 49.
- Mọi click, shift-click, drag, kéo thả trong GUI đều bị chặn phía server.

## Dãy mục tiêu mỗi ngày

- 00:00 giờ `Asia/Ho_Chi_Minh` (cấu hình `timezone`) server sinh dãy 7 vật phẩm mục tiêu
  mới và ghi vào bảng `veso_daily` với khóa `yyyy-MM-dd`.
- Restart server không sinh lại: muc tieu da co trong DB duoc doc lai nguyen ven.
- Dãy mục tiêu được bốc từ pool **400 vật phẩm hợp lệ, kiếm được** trong
  `VesoItems` (không có item kỹ thuật/không kiếm được). Trùng lặp được phép.
- Admin có thể xem lại bằng `/rq veso status` và sinh lại dãy của hôm nay bằng
  `/rq veso reroll` (ghi audit log).

## So khớp và thưởng

Thứ tự không quan trọng. Server đếm số lần xuất hiện của từng item (multiset) rồi lấy
phần giao nhỏ nhất để không đếm trùng.

| Trùng | Thưởng (Point) |
| --- | --- |
| 0 | 0 |
| 1 | 10 |
| 2 | 30 |
| 3 | 200 |
| 4 | 2.000 |
| 5 | 25.000 |
| 6 | 250.000 |
| 7 | **2.000.000** |

Bảng thưởng nằm trong `rewards` của cấu hình và luôn bị chặn trần 2.000.000 Point.

## Nhận thưởng và quỹ máy chủ

1. Vé được đánh dấu `claimed = 1` bằng một câu `UPDATE ... WHERE claimed = 0`
   (atomic) trước khi cộng Point, nên không thể nhận hai lần.
2. Cộng **đủ** Point cho người chơi.
3. Trừ đúng số Point đó khỏi quỹ máy chủ (`server_bank` dùng chung của core).
4. Nếu quỹ không đủ: vẫn trả đủ Point, quỹ đưa về 0, ghi WARN log chi tiết
   (người chơi, mã vé, số Point, số thiếu) và gửi cảnh báo cho mọi admin đang online.

## Hết hạn 00:00

- Vé chỉ dùng trong ngày phát hành (`ticket.day == hôm nay`).
- Vé hết hạn bị xoá khỏi túi khi người chơi vào server (`purge_expired_on_join`),
  khi kiểm tra túi định kỳ mỗi 60 giây, và khi chuột phải vào vé — kèm thông báo ngắn.

## Dữ liệu (SQLite dùng chung `rankquest.db`)

```sql
veso_daily(day PK, target_items, created_at)
veso_tickets(ticket_id PK, owner_uuid, owner_name, day, target_items,
             revealed_mask, claimed, created_at)
```

`target_items` lưu 7 item id cách nhau bởi `|`. `revealed_mask` là bitmask 7 bit.

## Cấu hình `config/rankquest/veso/veso.json`

| Khóa | Mặc định | Ý nghĩa |
| --- | --- | --- |
| `ticket_price` | 20 | Giá 1 vé (Point) |
| `timezone` | `Asia/Ho_Chi_Minh` | Múi giờ tính ngày và mốc 00:00 |
| `purge_expired_on_join` | true | Xoá vé hết hạn khi người chơi vào server |
| `rewards` | 0,10,30,200,2000,25000,250000,2000000 | Thưởng theo 0..7 ô trùng |
| `messages` | (tiếng Việt) | Toàn bộ câu thông báo/GUI |

`/rq veso reload` nạp lại file mà không cần restart.

## Lệnh

| Lệnh | Quyền | Mô tả |
| --- | --- | --- |
| `/veso` | người chơi | Mở GUI mua vé |
| `/veso info` | người chơi | Xem dãy mục tiêu, bảng thưởng, số dư |
| `/rq veso status` | mọi người | Như `/veso info` |
| `/rq veso reload` | admin/console | Nạp lại `veso.json` |
| `/rq veso reroll` | admin/console | Sinh lại dãy mục tiêu của hôm nay |
