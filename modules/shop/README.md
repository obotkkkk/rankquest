# RankQuest Shop – Shop Hub API

`rankquest-shop` là module trung tâm cho cửa hàng của server. Module này:

- đăng ký lệnh `/shopgui` (và alias `/shop`);
- quản lý GUI Shop Hub dạng Hopper 5 ô;
- cung cấp API công khai để module khác đăng ký Shop;
- cung cấp sẵn Set Shop Rank (mở trực tiếp GUI `/rank`) và Shop VIP (mở thẳng
  GUI mua vé/rank VIP);
- giữ nguyên các lệnh và tính năng hiện có của module shop (`/shopvip`,
  `/ah`). Phần mua/bán vật phẩm (`/itemshop`, `/sell`, `/sellgui`,
  `/sellall`) đã chuyển sang module `rankquest-economyshop`.
- Kill Bounty (`/bounty`, `/ah kill`) đã được gỡ bỏ; tính năng truy nã do module
  `rankquest-truyna` đảm nhiệm.

## Lệnh `/shopgui`

Khi người chơi chạy `/shopgui`, server mở GUI Hopper 5 ô có tiêu đề tiếng Việt:

| Ô (GUI index) | Slot API | Nội dung mặc định |
| --- | --- | --- |
| 1 | `0` | **Set Shop Rank** – mở trực tiếp GUI `/rank` hiện tại |
| 2 | `1` | **Shop VIP** – mở thẳng GUI mua vé/rank VIP |
| 3 | `2` | Trống – dành cho module khác đăng ký |
| 4 | `3` | Trống – dành cho module khác đăng ký |
| 5 | `4` | Trống – dành cho module khác đăng ký |

- Slot chưa đăng ký chỉ hiển thị vật phẩm trang trí “Chưa có Shop”, không có
  chức năng giả.
- Click Set Shop Rank gọi handler dùng chung của `/rank` để mở trực tiếp
  `RankGui` hiện tại; không tạo GUI Rank mới và không đổi RankManager.
- Click Shop VIP mở thẳng GUI danh sách vé/rank VIP (`VipRankShop.openPurchaseGui`),
  không qua menu lựa chọn Shop VIP trung gian. `/shopvip` cũng dùng cùng entry
  point này.
- GUI là server-side, không cần client mod. Toàn bộ click, shift-click, drag,
  hotbar swap, nhặt/thả item và click ngoài đều bị chặn ở server.
- Mỗi lần mở tạo container/menu/trạng thái riêng cho từng người chơi.

## API công khai

Các class public nằm trong package `com.rankquest.shop`:

- `RankQuestShop.getRegistry()` – lấy `ShopRegistry` toàn cục.
- `ShopRegistry` – đăng ký, hủy, kiểm tra và lấy danh sách Shop.
- `ShopEntry` – mô tả một Shop: `id`, `displayName`, `icon`, `slot`,
  `description`, `openHandler`.
- `ShopOpenHandler` – functional interface `void open(ServerPlayer player)`.

### `ShopRegistry`

```java
public final class ShopRegistry {
    boolean registerShop(ShopEntry entry);
    boolean unregisterShop(String shopId);
    Optional<ShopEntry> getShop(String shopId);
    boolean hasShop(String shopId);          // alias: isRegistered/containsShop
    Collection<ShopEntry> getRegisteredShops();
    Optional<ShopEntry> getShopAtSlot(int slot);
}
```

Quy tắc:

- `slot` chỉ nhận `0..4` (tương ứng 5 ô Hopper).
- Slot `0` (Set Shop Rank) và slot `1` (Shop VIP) được bảo vệ; module ngoài chỉ
  được đăng ký slot `2..4` (ô 3, 4, 5).
- Không cho trùng `id`.
- Không cho hai Shop chiếm cùng một slot.
- Không cho module khác đăng ký đè các `id` nội bộ (`rank`, `set-rank`,
  `shop-rank`, `vip-rank`, `shop-vip`, `vip`) hoặc chiếm slot `0`/`1`.
- Không thể hủy đăng ký Set Shop Rank hoặc Shop VIP nội bộ.
- `registerShop` ném `IllegalArgumentException` khi dữ liệu trùng/không hợp lệ;
  `unregisterShop` trả `false` nếu ID không tồn tại.
- Các thao tác registry được đồng bộ hóa và trả snapshot bất biến.

### `ShopEntry`

```java
new ShopEntry(
    "customshop",                 // id duy nhất
    "§a§lShop vật phẩm",         // tên hiển thị
    new ItemStack(Items.EMERALD), // icon (được copy phòng thủ)
    2,                            // slot module ngoài: 2..4 (ô 3..5)
    "§7Mở cửa hàng vật phẩm",    // mô tả (có thể nhiều dòng bằng \n)
    player -> CustomShopGui.open(player)
);
```

Các getter có cả dạng `id()`, `displayName()`, `icon()`, `slot()`,
`description()`, `openHandler()` và dạng JavaBean `getId()`, `getDisplayName()`,
`getIcon()`, `getSlot()`, `getDescription()`, `getOpenHandler()`.

## Tích hợp module mới

Module mới chỉ cần phụ thuộc API của `rankquest-shop`, không sửa code
`rankquest-shop`. Xem module ví dụ hoàn chỉnh trong
[`examples/rankquest-customshop`](../../examples/rankquest-customshop).

### 1. Khai báo dependency

Trong multi-module repo (`build.gradle` của module mới):

```gradle
base {
    archivesName = 'rankquest-customshop'
}

dependencies {
    implementation project(':rankquest-shop')
}
```

Repo gốc đã tự thêm `rankquest-core` cho mọi module không phải core. Nếu build
tách repo, thêm cả dependency `rankquest-core` và `rankquest-shop` cùng phiên
bản.

Trong `src/main/resources/fabric.mod.json`:

```json
{
  "schemaVersion": 1,
  "id": "rankquest-customshop",
  "version": "${version}",
  "entrypoints": {
    "main": ["com.rankquest.customshop.RankQuestCustomShop"]
  },
  "depends": {
    "fabricloader": ">=0.20.1",
    "minecraft": "~1.21.11",
    "java": ">=21",
    "fabric-api": "*",
    "rankquest-core": ">=1.0.0",
    "rankquest-shop": ">=1.8.0"
  }
}
```

### 2. Đăng ký Shop khi khởi tạo

```java
package com.rankquest.customshop;

import com.rankquest.shop.RankQuestShop;
import com.rankquest.shop.ShopEntry;
import com.rankquest.shop.ShopRegistry;
import net.fabricmc.api.ModInitializer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public final class RankQuestCustomShop implements ModInitializer {
    @Override
    public void onInitialize() {
        ShopRegistry registry = RankQuestShop.getRegistry();
        if (registry.hasShop("customshop")) {
            return; // tránh đăng ký trùng khi reload
        }
        registry.registerShop(new ShopEntry(
                "customshop",
                "§a§lShop vật phẩm",
                new ItemStack(Items.EMERALD),
                2,
                "§7Mở cửa hàng vật phẩm",
                player -> CustomShopGui.open(player)
        ));
    }
}
```

Sau khi module được cài, chạy `/shopgui`: ô 3 tự động hiển thị Shop vừa đăng
ký. Khi click, `/shopgui` gọi `openHandler` và module mở GUI riêng của nó;
không cần sửa `rankquest-shop`.

### 3. Hủy đăng ký / reload

```java
ShopRegistry registry = RankQuestShop.getRegistry();
registry.unregisterShop("customshop");
registry.registerShop(entry);
```

Khuyến nghị: trước khi đăng ký thì kiểm tra `hasShop(id)` hoặc hủy đăng ký cũ
trước, để reload không đăng ký trùng. Việc gọi đúng lifecycle là trách nhiệm
của module sở hữu Shop.

### 4. Module mở rộng không được cài

Nếu module mở rộng vắng mặt, slot đó chỉ hiển thị trạng thái chưa khả dụng.
Không có class nào của module mở rộng bị `rankquest-shop` tham chiếu trực tiếp.

### 5. Lỗi và server thread

- `openHandler` luôn được gọi trên server thread.
- Nếu handler ném lỗi, lỗi được log lại và người chơi nhận thông báo tiếng
  Việt; server không crash.
- Nếu Shop bị hủy đăng ký sau khi GUI đã mở, click vào slot cũ sẽ không gọi
  handler nữa.
- Click từ người chơi không phải chủ GUI, hoặc GUI đã đóng, bị bỏ qua.

## Set Shop Rank và Shop VIP

`rank` (Set Shop Rank) đăng ký sẵn ở slot `0`, `vip-rank` (Shop VIP) đăng ký sẵn
ở slot `1` khi module khởi tạo, idempotent khi reload. Module khác không thể ghi
đè ID, chiếm slot hoặc hủy đăng ký hai Shop nội bộ này.

- Set Shop Rank gọi handler dùng chung `RankQuestRank.openRankGui(player)` của
  `/rank`, mở trực tiếp `RankGui` hiện tại; `/rank` giữ nguyên hành vi.
- Shop VIP dùng chung `RankQuestShop.openVipPurchaseGui(player)` cho `/shopvip`,
  slot 2 của `/shopgui` và lựa chọn VIP cũ: tất cả mở thẳng GUI mua vé/rank VIP.
- Toàn bộ GUI, giá Point, quyền lợi rank, cơ chế mua và tích hợp RankManager của
  Shop VIP được giữ nguyên.

## Mua bán vật phẩm

Các lệnh `/itemshop`, `/sell`, `/sellgui`, `/sellall` và cấu hình `shop.json`
đã chuyển sang module [`rankquest-economyshop`](../economyshop/README.md).
Module shop không còn xử lý mua/bán vật phẩm và không chứa `sell.json`.

## Kiểm thử

Chạy:

```sh
./gradlew :rankquest-shop:test
./gradlew build
```

Test của module bao gồm: đăng ký/hủy, trùng ID, trùng slot, slot ngoài 0..4,
bảo vệ Set Shop Rank + Shop VIP, giới hạn module ngoài vào slot 2..4,
idempotent reload, snapshot bất biến và copy icon phòng thủ.
