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

### Dữ liệu mặc định

10 danh mục, 469 vật phẩm:

- `blocks` (Khối xây dựng), `wood` (Gỗ), `ores` (Khoáng sản), `farming`
  (Nông phẩm), `food` (Đồ ăn), `mobdrops` (Đồ quái): mua và bán lại.
- `pvp_gear` (PvP: trang bị), `pvp_items` (PvP: vật phẩm), `enchanted_books`
  (Sách phù phép), `potions` (Thuốc): chỉ mua, **không bán lại**.
- Giá bán ≈ 20–25% giá mua; các mốc từ `sell.json` cũ được giữ nguyên:
  cobblestone 0.20/0.05, oak_log 1.00/0.20, coal 1.00/0.25, copper_ingot 2.50/0.75,
  iron_ingot 5.00/1.50, gold_ingot 12.00/3.00, diamond 50.00/12.50,
  emerald 40.00/10.00, wheat 0.50/0.10, netherite_ingot 500.00/200.00.
- Mốc PvP: ender_pearl 10, wind_charge 4, end_crystal 40, golden_apple 60,
  totem_of_undying 300, netherite_ingot 500, enchanted_golden_apple 2000.
- Sách phù phép ở cấp tối đa vanilla; thuốc gồm `potion`, `splash_potion`,
  `tipped_arrow` cho hồi máu, hồi phục, sức mạnh, tốc độ, kháng lửa, rơi chậm.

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
