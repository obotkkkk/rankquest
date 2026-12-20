# AGENT: tạo module `rankquest-economyshop`

## 0. Nhiệm vụ

Trong repo https://github.com/obotkkkk/rankquest, tạo module Fabric server-side mới
`modules/economyshop`, làm lại trải nghiệm của plugin EconomyShopGUI
(https://modrinth.com/plugin/economyshopgui/gallery): shop mua vật phẩm theo danh mục
và GUI bán đồ. Module gắn vào Shop Hub qua API của `rankquest-shop`, chiếm đúng 2 slot.

**Đây là viết mới, không phải port.** EconomyShopGUI là plugin Bukkit/Paper, repo này là
Fabric. Chỉ tham khảo hành vi và bố cục trong gallery. Không decompile jar, không chép
code, config, file ngôn ngữ hay asset của plugin. Không dùng tên "EconomyShopGUI" trong
giao diện.

Đọc trước: `KICKOFF.md`, `SPEC.md` mục 0–2, `CORE.md`, `modules/shop/README.md`,
`examples/rankquest-customshop`, và trong module shop: `ShopRegistry`, `ShopEntry`,
`NormalShopGui`, `SellGui`, `SellCommands`, `ShulkerSellEngine`, `SellConfig`.
Tài liệu này được viết theo bản 1.8.2 (commit b5bb3a8). Nếu code đã khác, tin vào code.

## 1. Ràng buộc

- Module mới **thay thế** phần mua bán vật phẩm của `rankquest-shop`. Trong module shop,
  gỡ `/sell`, `/sellgui`, `SellGui`, `SellCommands`, `SellEngine`, `ShulkerSellEngine`,
  `SellConfig`, `NormalShopGui`, `NormalShopCategory`, `sell.json` và test liên quan.
  Tìm mọi chỗ tham chiếu trước khi xóa. Logic còn cần (khóa giao dịch, bán Shulker Box)
  thì chuyển sang module mới kèm test.
- Giữ nguyên Hub, Shop Rank, Shop VIP, `/ah`, `/bounty`, `core` và các module khác.
- Không xóa file `shop/sell.json` đang có trên server.
- Ngoài module mới và phần gỡ nói trên, chỉ sửa `settings.gradle` (thêm
  `'economyshop' : 'rankquest-economyshop'`), README và CHANGELOG.
- Không đổi phiên bản Minecraft, Loader, Loom, Fabric API, Java. Không thêm thư viện ngoài,
  không cần client mod. Chữ hiển thị là tiếng Việt.
- Tiền là Point, dùng `BigDecimal` và `PointAmount`. Không dùng `double`/`float`.
- Lệnh của module mới, đăng ký qua `CommandRegistry.addPlayer`: `/itemshop`, `/sellgui`,
  `/sell` (đồ đang cầm), `/sellall hand|inventory|<item>`. `/shop` và `/shopgui` vẫn thuộc
  module shop.

## 2. Gắn vào Shop Hub

`build.gradle`:

```gradle
base { archivesName = 'rankquest-economyshop' }
dependencies { implementation project(':rankquest-shop') }
```

`fabric.mod.json` phụ thuộc `rankquest-core` và `rankquest-shop >=1.8.0`, theo mẫu ví dụ.

| ID | Ô hiển thị | Slot API | Icon | Handler |
| --- | --- | --- | --- | --- |
| `eco-shop` | 3 | `2` | `Items.CHEST` | `ItemShopGui::open` |
| `eco-sell` | 4 | `3` | `Items.HOPPER` | `ItemSellGui::open` (cũng là `/sellgui`) |

- Đăng ký bằng `RankQuestShop.getRegistry().registerShop(new ShopEntry(...))`.
- Kiểm tra `hasShop(id)` trước để init lại không đăng ký trùng.
- Nếu slot đã bị module khác chiếm (ví dụ `rankquest-customshop` dùng slot 2), log lỗi rõ
  ràng và không làm crash server. Không tự chuyển sang slot khác.
- Slot `4` để trống.

## 3. Dữ liệu shop (agent tự sinh)

File `<configDir>/economyshop/shop.json`, tạo từ resource mặc định nếu chưa có. Agent phải
viết đầy đủ file mặc định này, không để mẫu vài món.

```json
{
  "schemaVersion": 1,
  "categories": [
    { "id": "pvp", "name": "PvP", "icon": "minecraft:diamond_sword",
      "items": [
        { "item": "minecraft:totem_of_undying", "buy": "300.00" },
        { "item": "minecraft:enchanted_book", "enchantments": { "minecraft:sharpness": 5 }, "buy": "600.00" },
        { "item": "minecraft:splash_potion", "potion": "minecraft:strong_healing", "buy": "25.00" }
      ] },
    { "id": "ores", "name": "Khoáng sản", "icon": "minecraft:diamond",
      "items": [ { "item": "minecraft:diamond", "buy": "50.00", "sell": "12.50" } ] }
  ]
}
```

Thiếu `buy` hoặc `sell` thì tắt chiều đó. Giữ đúng thứ tự trong file.

### Danh mục

| Danh mục | Nội dung | Bán lại |
| --- | --- | --- |
| Khối xây dựng | đá, đất, cát, kính, len, bê tông, gạch, đất nung | có |
| Gỗ | mọi loại gỗ, ván, lá, cây non | có |
| Khoáng sản | than, đồng, sắt, vàng, redstone, lapis, thạch anh, kim cương, ngọc lục bảo, netherite | có |
| Nông phẩm | lúa mì, củ, mía, bí, dưa, nấm, hạt giống, hoa | có |
| Đồ ăn | bánh mì, thịt sống và chín, cá, táo, bánh, súp | có |
| Đồ quái | xương, thịt thối, tơ nhện, mắt nhện, thuốc súng, bóng slime, que blaze, nước mắt ghast, da | có |
| PvP: trang bị | giáp, kiếm, rìu, cung, nỏ, khiên, đinh ba, chùy, tên | **không** |
| PvP: vật phẩm | totem, ender pearl, wind charge, end crystal, mỏ neo hồi sinh, táo vàng, táo vàng phù phép | **không** |
| Sách phù phép | cấp tối đa vanilla của các phù phép chiến đấu, công cụ và giáp | **không** |
| Thuốc | thuốc uống, thuốc ném, tên tẩm thuốc: hồi máu, hồi phục, sức mạnh, tốc độ, kháng lửa, rơi chậm | **không** |

- Đồ PvP là đồ trơn, không phù phép sẵn.
- Mọi ID, phù phép và loại thuốc phải kiểm với registry 1.21.11 bằng test. Không đoán ID.
- Mỗi vật phẩm (item + component) chỉ xuất hiện một lần trong toàn file.
- Không bán: bedrock, spawner, command block, barrier và đồ chỉ dành cho creative.

### Quy tắc giá (mức "vừa, phải cày một lúc")

- Món đã có trong `sell.json` cũ của repo thì lấy giá đó làm mốc.
- `sell` bằng khoảng 20–25% `buy`. Đồ farm tự động được (sắt, mía, đồ quái) lấy giá bán
  thấp trong khoảng đó hoặc thấp hơn.
- Mốc PvP: ender pearl 10, wind charge 4, end crystal 40, táo vàng 60, totem 300,
  netherite ingot 500, táo vàng phù phép 2000.
- Trang bị kim cương/netherite phải đắt hơn giá mua nguyên liệu để chế ra nó.
- Test duyệt recipe của game: giá bán tổng sản phẩm không được cao hơn giá mua tổng nguyên
  liệu (gồm cả nung và chế khối ↔ thỏi).
- Cuối công việc, xuất bảng toàn bộ giá để chủ server duyệt.

### Nạp config

Kiểm tra ID, trùng lặp, giá âm hoặc bằng 0, `sell` > `buy`. File lỗi thì log, giữ bản hợp
lệ gần nhất, **không bao giờ ghi đè file của admin**. `/rq economyshop reload` chỉ cho admin.

## 4. GUI

Tất cả là menu rương server-side.

**Danh mục (`/itemshop`)**: rương 54 ô, mỗi danh mục một icon, có nút về Hub và nút đóng.

**Vật phẩm (54 ô)**: 28 item mỗi trang, không giới hạn số trang, lore ghi giá mua và giá bán.
Click trái mở màn mua. Click phải bán 1. Shift + click phải bán hết item đó trong túi.
Có nút trang trước, trang sau, quay lại, đóng, và số Point hiện có.

**Màn mua (27 ô)**: chỉnh số lượng −64/−16/−1/+1/+16/+64, giới hạn 1–2304, tôn trọng
max stack của item. Hiện đơn giá, tổng tiền, nút Xác nhận và Hủy.

**Bán (`/sellgui`, 54 ô)**: 45 ô đầu để đặt đồ, hàng cuối là thanh điều khiển có tổng
tiền tạm tính và nút Bán. Chỉ bán khi bấm nút.
Đóng GUI thì trả toàn bộ đồ, không tự bán.

## 5. An toàn giao dịch và vật phẩm

Phần này quan trọng hơn giao diện.

- Mọi menu có nút bấm phải chặn lấy item: click thường, shift-click, kéo, phím số, đổi
  offhand, double-click gom stack. Override cả `clicked` và `quickMoveStack`.
- Menu bán phải override `removed()` để trả đồ còn trong 45 ô về túi, đầy thì drop.
  Phải đúng khi: đóng bằng Esc, ngắt kết nối, chết, server tắt, mở menu khác.
  **Không chép nguyên `SellGui` cũ**: nó không override `removed()` nên làm mất đồ.
- Shift-click từ túi chỉ được vào 45 ô chứa đồ, không vào hàng điều khiển.
- Chỉ bán item "sạch" (không custom name, phù phép, dữ liệu container hay component khác
  mặc định), so bằng `ItemStack.isSameItemSameComponents` với stack mới. Item khác trả lại.
  Shulker Box: chỉ bán đồ bên trong có giá, không bao giờ bán bản thân box, giữ đúng quy tắc
  hiện có trong README của module shop.
- Một khóa theo người chơi cho mọi giao dịch. `/sell`, `/sellall`,
  GUI mua và GUI bán đều dùng khóa này.
- Mua: trừ tiền bằng `RankQuestAPI.economy().subtractDecimalSync` qua
  `RankQuestAPI.database().async`, rồi giao đồ trên server thread. Người chơi đã thoát
  trước khi giao thì hoàn tiền và ghi log. Giao số lượng lớn thì tách theo max stack.
- Bán: lập kế hoạch, ghi Point, ghi thành công mới xóa item. Item không được đổi chỗ giữa
  hai bước: khóa menu trong lúc giao dịch hoặc rút item ra bộ đệm và trả lại nếu thất bại.
- Reason: `shop.buy.eco`, `shop.sell.eco`, `shop.refund.eco`. Mỗi giao dịch một idempotency
  key duy nhất.
- Giá và số lượng luôn tính lại ở server lúc bấm, không tin dữ liệu lưu trong item GUI.

## 6. Làm theo phase

Xong mỗi phase thì build, test, báo PASS/FAIL kèm output. Không nhảy phase.

1. Khung module, đăng ký 2 slot.
2. Schema, nạp config, sinh `shop.json` đầy đủ, test ID và giá.
3. Shop mua, gồm sách phù phép và thuốc.
4. `/sell`, `/sellall`, `/sellgui`.
5. Gỡ phần cũ trong module shop (mục 1).
6. README, CHANGELOG, chạy `./gradlew build` toàn repo.

Phase 4 và 5 phải cùng một bản phát hành, để không bị trùng lệnh `/sell`, `/sellgui`.
Trong lúc phát triển phase 4 có thể gỡ đăng ký hai lệnh cũ trước.
Build theo `KICKOFF.md` (cần JDK 25 để chạy Gradle, bytecode Java 21).

## 7. Tiêu chí nghiệm thu

- [ ] `/shopgui`: ô 3 là shop vật phẩm, ô 4 là GUI bán, ô 5 trống.
- [ ] Đủ các danh mục ở mục 3, không có ô lỗi hay item thiếu giá.
- [ ] Sách và thuốc mua về đúng phù phép, đúng hiệu ứng.
- [ ] Đồ PvP, sách, thuốc không bán lại được bằng bất kỳ lệnh nào.
- [ ] Không có vòng mua, chế, bán lại có lãi.
- [ ] Không đủ Point thì không trừ tiền, không giao đồ. Túi đầy thì đồ rơi ra.
- [ ] GUI bán: Esc, thoát game, chết đều không mất hay nhân đôi đồ.
- [ ] Spam click chỉ tạo một giao dịch.
- [ ] Không lấy được item trang trí bằng bất kỳ kiểu click nào.
- [ ] `/ah`, `/bounty`, Shop Rank, Shop VIP vẫn chạy và test cũ còn lại đều pass.

Mục nào cần người chơi thật mà bạn không tự kiểm được thì ghi "CHƯA KIỂM", không ghi PASS.
