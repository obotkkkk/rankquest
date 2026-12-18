# rankquest-economyshop

Module mua/bán vật phẩm bằng Point cho RankQuest (Fabric 1.21.11, server-side).
Module này thay thế phần mua/bán vật phẩm cũ của `rankquest-shop` và gắn vào
Shop Hub qua API `rankquest-shop>=1.8.0`.

## Phụ thuộc

- `rankquest-core >=1.0.0` (Point economy, database, permission)
- `rankquest-shop >=1.8.0` (Shop Hub / ShopRegistry API)

## Shop Hub

| Ô | Slot API | Shop ID | Nội dung | Icon |
| --- | --- | --- | --- | --- |
| 3 | `2` | `eco-shop` | Shop vật phẩm | `Items.CHEST` |
| 4 | `3` | `eco-sell` | GUI bán vật phẩm | `Items.HOPPER` |
| 5 | `4` | — | Trống (dành cho module khác) | — |

- Đăng ký idempotent: đã có ID thì bỏ qua.
- Nếu slot đã bị module khác chiếm (ví dụ `rankquest-customshop` dùng slot 2),
  module log lỗi rõ ràng và bỏ qua, không crash và không tự chuyển slot.

## Lệnh

| Lệnh | Mô tả |
| --- | --- |
| `/itemshop` | Mở shop mua vật phẩm (danh mục -> vật phẩm -> chọn số lượng) |
| `/sellgui` | Mở GUI bán 54 ô (45 ô đặt đồ + thanh điều khiển); slot 45 là nút "← Quay lại menu /shop" (trả đồ về túi rồi mở lại Shop Hub) |
| `/sell` | Bán đồ đang cầm trên tay |
| `/sellhand` | Bán đồ đang cầm trên tay (alias của `/sell`) |
| `/sellall [hand]` | Bán mọi stack **cùng loại** với vật phẩm đang cầm trên tay chính (không tham số = `hand`); tay trống hoặc item không có giá thì báo lỗi và không bán gì |
| `/rq economyshop reload` | Tải lại `economyshop/shop.json` (chỉ admin/console) |

`/shop` và `/shopgui` vẫn thuộc `rankquest-shop`; `/shopvip`, `/rank`, `/ah` giữ nguyên.
Kill Bounty (`/bounty`) đã bị gỡ; truy nã dùng module `rankquest-truyna`.

## Cấu hình

File: `config/rankquest/economyshop/shop.json` (resource mặc định
`rankquest/economyshop/shop.json` trong jar).

- Chưa có file -> chép bản mặc định ra một lần.
- File cũ chưa có marker `.pricing-v2` (ví dụ từ v1.8.6): tự động migration một lần,
  backup ra `shop.json.bak-v1.8.6` trước khi ghi, sau đó tạo marker để không sửa lại
  chỉnh sửa tay của admin. Migration idempotent, đọc `shop/sell.json` cũ (nếu có) chỉ
  để gộp 10 item legacy, không dùng cho giao dịch.
- Nạp lỗi -> log và giữ bản hợp lệ gần nhất; không ghi đè file hợp lệ đang dùng.
- Kiểm tra: ID danh mục, ID item/thuốc/phù phép theo registry 1.21.11, không trùng
  `item + component`, giá `> 0`, `sell < buy`, chặn item cấm (bedrock, spawner,
  command block, barrier, spawn egg,...).
- **Toàn bộ `/itemshop`, `/sellgui`, `/sell`, `/sellhand`, `/sellall` chỉ đọc giá từ
  `economyshop/shop.json`.** Không module nào đọc `shop/sell.json` để giao dịch.
  `buy` = giá player mua từ shop, `sell` = giá player bán cho shop, luôn `sell < buy`.

Cấu trúc:

```json
{
  "schemaVersion": 1,
  "categories": [
    {
      "id": "ores",
      "name": "Khoáng sản",
      "icon": "minecraft:diamond",
      "items": [
        { "item": "minecraft:diamond", "buy": "1344", "sell": "1300" },
        { "item": "minecraft:enchanted_book",
          "enchantments": { "minecraft:sharpness": 5 }, "buy": "600.00" },
        { "item": "minecraft:splash_potion", "potion": "minecraft:strong_healing",
          "buy": "25.00" }
      ]
    }
  ]
}
```

Thiếu `buy` hoặc `sell` thì tắt chiều đó. Thứ tự trong file được giữ nguyên.

### Dữ liệu mặc định (v1.8.6 đã migration, Survival FAST+)

10 danh mục, 450 vật phẩm (449 của v1.8.6 + `minecraft:netherite_ingot` từ `sell.json`
legacy 10 item):

- `blocks` (63), `minerals` (17), `farming` (46), `food` (24), `mob_drops` (18),
  `fishing` (10), `redstone` (28), `tools` (42), `decoration` (159): mua và bán lại.
- `enchantments` (43): đủ toàn bộ sách phù phép vanilla cấp tối đa, **chỉ mua,
  không bán lại** (giữ nguyên tính năng v1.8.6).
- Không bán shulker box/shell, totem, elytra, mace, heavy core, enchanted golden apple,
  spawn egg; riêng `netherite_ingot` được gộp lại từ `sell.json` cũ với giá mua 500,
  giá bán 484.
- Giá mua giữ nguyên toàn bộ theo v1.8.6 (cobblestone 9, oak_log 22, coal 50,
  copper_ingot 73, iron_ingot 134, gold_ingot 213, diamond 1344, emerald 1008,
  wheat 27, ender_pearl 246, iron_chain 60; giáp/công cụ giữ giá cao hơn nguyên liệu).
- Giá bán toàn bộ item bán được theo công thức **`sell = round_half_up(buy × 0.967)`**,
  tối đa `buy - 1` để luôn nhỏ hơn giá mua. Ví dụ: diamond 1344/1300, coal 50/48,
  iron_ingot 134/130, gold_ingot 213/206, emerald 1008/975, cobblestone 9/8,
  oak_log 22/21, wheat 27/26, netherite_ingot 500/484.
- Backup trước migration: `modules/economyshop/backup/shop-v1.8.6.json`; nguồn 10 item
  legacy: `modules/economyshop/backup/legacy-shop-sell.json`.
- Gói cấu hình sẵn cho server (chỉ còn đúng `config/rankquest/economyshop/shop.json`)
  nằm ở `rankquest_survival_fast_plus_1.21.11_config_fixed.zip`.
- Lưu ý kinh tế: tỉ lệ bán 96.7% theo yêu cầu đồng nghĩa người chơi có thể mua nguyên
  liệu rồi chế/bán lại một số recipe vanilla có lãi; test cũ chống arbitrage recipe đã
  được thay bằng test công thức giá mới.

## Mua hàng

- Danh mục (54 ô) -> danh sách vật phẩm (28 ô/trang, không giới hạn trang).
- Click trái: mở màn chọn số lượng (`-64/-16/-1/+1/+16/+64`, 1–2304, chia stack
  theo max stack của item). Click phải: bán 1. Shift + Click: bán hết loại đó.
- Chỉ trừ Point qua `RankQuestAPI.economy().subtractDecimalSync` trên thread DB
  (reason `shop.buy.eco`, idempotency key duy nhất), sau đó giao đồ trên server
  thread; giao số lượng lớn tách theo max stack; túi đầy thì đồ rơi xuống đất.
- Người chơi thoát trước khi nhận -> hoàn Point (reason `shop.refund.eco`) + log.
- Một khóa theo người chơi (`ShopLocks`) cho mọi giao dịch mua/bán.

## Bán hàng

- `/sellgui`: 45 ô đầu để đặt đồ; hàng cuối hiển thị tổng tạm tính và nút **Bán**.
  Chỉ bán khi bấm nút; đóng GUI (Esc, ngắt kết nối, chết, server tắt, mở menu khác)
  trả lại toàn bộ đồ còn trong 45 ô (túi đầy thì drop). Không bao giờ tự bán khi đóng.
- Chỉ bán item **sạch**: `ItemStack.isSameItemSameComponents` với stack mới, nên
  item có custom name, phù phép, damage, container hay component lạ đều không bán được.
- Giao dịch bán: lập kế hoạch -> rút đồ vào bộ đệm -> cộng Point
  (`shop.sell.eco` trên thread DB) -> thành công mới trả lại đồ không bán được;
  thất bại thì trả lại toàn bộ đồ.
- Chặn mọi thao tác lấy item trang trí: click thường, shift-click, kéo, phím số,
  offhand, double-click, ném bỏ, thả ngoài GUI. Shift-click từ túi chỉ vào 45 ô bán.

## Shulker Box

- Đặt Shulker Box vào `/sellgui` hoặc dùng `/sell`: chỉ bán item con **sạch** có giá
  bán; item không bán được giữ nguyên trong box; box (và box lồng nhau tối đa 8 lớp)
  không bao giờ bị bán/xóa.
- Box đã cập nhật được trả lại; giữ nguyên loại/màu, custom name, lore, phù phép và
  mọi Data Components khác.

## Kiểm thử

```sh
./gradlew :rankquest-economyshop:test
./gradlew build
```

Bao gồm: nạp/validate cấu hình, ID/phù phép/thuốc theo registry 1.21.11, công thức
giá `buy × 0.967`, migration + backup + idempotent, `/sellhand` và `/sellgui` chỉ đọc
`economyshop/shop.json`, idempotency thanh toán, đăng ký slot Shop Hub, `SellEngine`,
`ShulkerSellEngine`, khóa giao dịch.

## Chưa hỗ trợ

- Chưa có chế độ đọc trực tiếp cấu hình YAML của EconomyShopGUI (Bukkit/Paper)
  hay lệnh import/convert; module dùng `shop.json` riêng ở trên.
- Chưa có bộ lệnh quản trị thêm/xóa/sửa sản phẩm qua lệnh (sửa file + reload).
