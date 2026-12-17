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
| `/sellgui` | Mở GUI bán 54 ô (45 ô đặt đồ + thanh điều khiển) |
| `/sell` | Bán đồ đang cầm trên tay |
| `/sellall hand\|inventory\|<item>` | Bán tất cả đồ cùng loại trên tay / toàn túi / một item ID |
| `/rq economyshop reload` | Tải lại `economyshop/shop.json` (chỉ admin/console) |

`/shop` và `/shopgui` vẫn thuộc `rankquest-shop`; `/shopvip`, `/rank`, `/ah`,
`/bounty` giữ nguyên.

## Cấu hình

File: `config/rankquest/economyshop/shop.json` (resource mặc định
`rankquest/economyshop/shop.json` trong jar).

- Chưa có file -> chép bản mặc định ra một lần.
- Không bao giờ ghi đè file của admin; nạp lỗi -> log và giữ bản hợp lệ gần nhất.
- Kiểm tra: ID danh mục, ID item/thuốc/phù phép theo registry 1.21.11, không trùng
  `item + component`, giá `> 0`, `sell <= buy`, chặn item cấm (bedrock, spawner,
  command block, barrier, spawn egg,...).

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
        { "item": "minecraft:diamond", "buy": "50.00", "sell": "12.50" },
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

### Dữ liệu mặc định (Survival FAST+ đã tối ưu)

10 danh mục, 449 vật phẩm, theo hồ sơ Survival FAST+ của server:

- `blocks` (63), `minerals` (16), `farming` (46), `food` (24), `mob_drops` (18),
  `fishing` (10), `redstone` (28), `tools` (42), `decoration` (159): mua và bán lại.
- `enchantments` (43): đủ toàn bộ sách phù phép vanilla cấp tối đa, **chỉ mua,
  không bán lại**.
- Không bán các món tiến trình/end-game: netherite, totem, elytra, mace, heavy core,
  shulker box/shell, enchanted golden apple, spawn egg...
- Thang giá mua theo Point của server (top thưởng 2000–5000/ngày, rank 2500+,
  Tài Xỉu min 100): cobblestone 9/2, oak_log 22/5, coal 50/11, copper_ingot 73/16,
  iron_ingot 134/29, gold_ingot 213/47, diamond 1344/296, emerald 1008/222,
  wheat 27/3, ender_pearl 246/54, iron_chain 60/13.
- Tỉ lệ giá bán ≈ 20–22% giá mua; nông sản 6–12% để chặn mua hạt/cây rồi trồng
  bán lại có lãi. Trang bị/công cụ (giáp kim cương/sắt, pickaxe, shears...) được
  đặt cao hơn tổng giá mua nguyên liệu chế tạo (vd. diamond helmet 7200,
  chestplate 11500, leggings 10000, boots 5800, diamond pickaxe 4400).
- Toàn bộ 187 recipe vanilla đã qua test chống arbitrage mua–chế–bán.
- Gói cấu hình đã sửa sẵn cho server (kèm `config/rankquest/economyshop/shop.json`)
  nằm ở `rankquest_survival_fast_plus_1.21.11_config_fixed.zip`.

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

Bao gồm: nạp/validate cấu hình, ID/phù phép/thuốc theo registry 1.21.11, chống
arbitrage theo recipe vanilla, đăng ký slot Shop Hub, `SellEngine`,
`ShulkerSellEngine`, khóa giao dịch.

## Chưa hỗ trợ

- Chưa có chế độ đọc trực tiếp cấu hình YAML của EconomyShopGUI (Bukkit/Paper)
  hay lệnh import/convert; module dùng `shop.json` riêng ở trên.
- Chưa có bộ lệnh quản trị thêm/xóa/sửa sản phẩm qua lệnh (sửa file + reload).
