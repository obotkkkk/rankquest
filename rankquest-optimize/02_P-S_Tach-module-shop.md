# P-S. Tách module SHOP riêng + đổi lệnh /shop, /shopvip (module mới `shop`, rank, core)

(Đọc `00_KICKOFF.md` trước: ràng buộc cứng + format báo cáo. Mỗi bước = 1 commit riêng, build + test xanh rồi mới sang bước sau.)

Đây là mục DUY NHẤT (cùng các bug đã liệt kê) được phép đổi hành vi nhìn thấy được. Làm TRƯỚC P-A..P-I
vì P-H sẽ đụng vào GUI shop; tách module trước để khỏi sửa 2 lần.

## Mục tiêu
Hiện `/shopvip` nằm trong module rank và mở GUI "full shop" (`ShopVipGui`). Đổi thành:
- Module Gradle mới `shop`, ngang hàng rank/quest/top/truyna/taixiu/thachdau, sở hữu mọi thứ về cửa hàng.
- `/shop` → mở GUI HUB gồm 3 shop. Shop 1 = Shop VIP (bán rank). Shop 2 và Shop 3 = chỗ trống
  "Sắp ra mắt" để sau này thêm 2 shop khác.
- `/shopvip` → mở THẲNG GUI bán rank (không qua hub).
- Sau này thêm shop mới = thêm 1 class + 1 dòng đăng ký. KHÔNG phải sửa hub, KHÔNG phải sửa module rank.

## Bước khảo sát (chỉ đọc, CHƯA sửa code) — báo cáo ngắn rồi mới làm tiếp
1. grep toàn bộ nơi dùng `ShopVipGui`, lệnh `/shopvip`, permission node, config key, message liên quan.
2. `ShopVipGui` hiện chứa những gì: phần nào là bán rank, phần nào KHÔNG phải rank (vé, kit...)?
   Nếu có mục không phải bán rank: mặc định GIỮ nguyên chúng trong GUI Shop VIP (không làm mất tính năng)
   và ghi vào báo cáo để tôi quyết định. Không tự xóa.
3. `ShopVipGui` gọi gì của rank (RankManager, owned, tickets, mua rank): qua API public hay chạm nội bộ?
4. Cách module được khai báo/bật tắt (SPEC.md, settings.gradle, entrypoint, ModuleRegistry nếu có) và cách
   khai báo lệnh (CommandRegistry). Làm module `shop` theo ĐÚNG mẫu của các module sẵn có.
5. `/shop` đã tồn tại với chức năng khác chưa? Nếu có → DỪNG VÀ HỎI.

## Thiết kế module `shop`
- `ShopModule`: đăng ký lệnh + registry theo mẫu module khác.
- `ShopCategory` (interface): `id()`, `title()`, `icon()`, `lore()`, `permission()` (nullable), `available()`,
  `open(ServerPlayer)`, `command()` (nullable, ví dụ `"shopvip"`).
- `ShopRegistry`: giữ danh sách theo thứ tự đăng ký, tối đa 3 shop (hằng `HUB_SIZE = 3`), từ chối id trùng.
- `ShopHubGui`: inventory 3 hàng, 3 shop ở ô 11/13/15. Ô chưa có shop hiện vật phẩm xám "Sắp ra mắt",
  click chỉ nhắn thông báo tiếng Việt. Hub chỉ dựng từ registry, KHÔNG chạm DB (mở tức thì).
- `VipRankShop` (implements `ShopCategory`, shop #1): chứa GUI bán rank chuyển từ rank sang.
  Click Shop 1 trong hub và lệnh `/shopvip` cùng gọi đúng một hàm `open(...)`.
  (Tùy chọn nếu đơn giản: nút "Quay lại" chỉ hiện khi GUI được mở từ hub.)
- Lệnh `/shop` và `/shopvip` đăng ký qua CommandRegistry, text 100% tiếng Việt. Lệnh của từng shop lấy từ
  `ShopCategory.command()` để shop sau này tự kèm lệnh riêng (vd. `/shop2`) mà không sửa hub.

## Phụ thuộc giữa các module
- `shop` → `core` + `rank` (chỉ qua API public). `rank` KHÔNG được phụ thuộc `shop`.
- Nếu `ShopVipGui` đang chạm nội bộ rank: thêm facade public vào rank (vd. `RankShopApi`: danh sách rank đang
  bán, giá, đã sở hữu, mua). CHỈ THÊM, không đổi/xóa chữ ký cũ. Cập nhật file bề mặt API (nếu test phủ rank) theo kiểu chỉ thêm.
- Gỡ `/shopvip` và `ShopVipGui` khỏi module rank (không đăng ký lệnh trùng ở 2 nơi).
- Module rank tắt: module shop vẫn nạp được; Shop VIP hiện "không khả dụng", `/shopvip` báo tiếng Việt, không crash.

## Giữ nguyên (không được đổi)
- Logic mua rank: DI CHUYỂN NGUYÊN VẸN, không viết lại. Vẫn qua `EconomyManager` với idempotency key cũ (I7),
  khóa người chơi NameKey (I13), giá/cấu hình cũ. Mua 2 lần liên tiếp vẫn chỉ trừ Point 1 lần.
- Cách nạp dữ liệu hiện có của GUI bán rank: chuyển nguyên trạng, KHÔNG thêm `db.sync` mới trên server thread (I9).
  Việc đổi sang async là của P-H, không làm ở đây.
- Permission node cũ của `/shopvip` giữ cho Shop VIP (để cấu hình LuckPerms cũ không hỏng). `/shop` dùng node mới,
  mặc định mở cho mọi người như `/shopvip` cũ. Trong hub, shop người chơi không có quyền hiện ở dạng khóa.
- Config: giữ tên file/khóa cấu hình shopvip hiện có. Nếu phải chuyển file thì đọc fallback chỗ cũ và tự migrate,
  không bắt admin sửa tay. Không đổi schema DB; nếu thật sự cần thì migration MỚI (additive).
- Tiêu đề GUI, âm thanh, thông báo mua rank giữ nguyên.

## Test bắt buộc
- `ShopRegistry`: thứ tự, giới hạn 3, từ chối id trùng.
- Test chứng minh khả năng mở rộng: đăng ký 2 `ShopCategory` giả làm shop 2 và 3 → hub hiện đúng
  mà KHÔNG sửa code hub.
- Hub: ánh xạ ô → shop đúng; ô "Sắp ra mắt" không mở gì.
- `/shop` mở hub; `/shopvip` mở thẳng `VipRankShop` (không qua hub).
- Test mua rank cũ + `EconomyTest` vẫn xanh, idempotency key không đổi.
- Rank tắt → shop không crash. Không còn đăng ký `/shopvip` ở module rank.
- `ApiSurfaceTest`, `MigrationCompatTest` xanh. Thử tay bằng `gradle runServer` nếu có thể,
  nếu chưa thử bằng client thật thì ghi rõ trong báo cáo.

## Tài liệu
Cập nhật SPEC.md (thêm module `shop`, bảng lệnh) và README. CHANGELOG + `version.txt` để ở bước bàn giao.

## Báo cáo thêm (ngoài format ở KICKOFF)
Bảng lệnh trước/sau:

| Lệnh | Trước | Sau |
|---|---|---|
| /shopvip | GUI full shop | GUI bán rank |
| /shop | (ghi theo khảo sát) | GUI hub 3 shop |

Kèm: danh sách mục không phải bán rank (nếu có) và cách đã xử lý; có thêm facade vào rank hay không.
