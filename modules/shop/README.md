# RankQuest Shop – Shop Hub API

`rankquest-shop` là module trung tâm cho cửa hàng của server. Module này:

- đăng ký lệnh `/shopgui` (và alias `/shop`);
- quản lý GUI Shop Hub dạng Hopper 5 ô;
- cung cấp API công khai để module khác đăng ký Shop;
- cung cấp sẵn Shop VIP / vé tạo rank hiện tại;
- giữ nguyên các lệnh và tính năng hiện có của module shop (`/shopvip`,
  `/sell`, `/sellgui`, `/ah`, `/bounty`).

## Lệnh `/shopgui`

Khi người chơi chạy `/shopgui`, server mở GUI Hopper 5 ô có tiêu đề tiếng Việt:

| Ô (GUI index) | Slot API | Nội dung mặc định |
| --- | --- | --- |
| 1 | `0` | Trống – chờ module khác đăng ký (ví dụ Shop vật phẩm) |
| 2 | `1` | **Shop VIP** có sẵn trong `rankquest-shop` |
| 3 | `2` | Trống – hiển thị trạng thái chưa khả dụng |
| 4 | `3` | Trống – hiển thị trạng thái chưa khả dụng |
| 5 | `4` | Trống – hiển thị trạng thái chưa khả dụng |

- Slot chưa đăng ký chỉ hiển thị vật phẩm trang trí “Chưa có Shop”, không có
  chức năng giả.
- Click Shop VIP mở nguyên GUI Shop VIP hiện tại (`VipRankShop`), không thay
  đổi rank, giá Point, quyền lợi, cơ chế mua hay dữ liệu RankManager.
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
- Không cho trùng `id`.
- Không cho hai Shop chiếm cùng một slot.
- Không cho module khác đăng ký đè `id` Shop VIP `vip-rank` hoặc chiếm slot
  VIP `1` khi Shop VIP đang đăng ký.
- Không thể hủy đăng ký Shop VIP nội bộ.
- `registerShop` ném `IllegalArgumentException` khi dữ liệu trùng/không hợp lệ;
  `unregisterShop` trả `false` nếu ID không tồn tại.
- Các thao tác registry được đồng bộ hóa và trả snapshot bất biến.

### `ShopEntry`

```java
new ShopEntry(
    "customshop",                 // id duy nhất
    "§a§lShop vật phẩm",         // tên hiển thị
    new ItemStack(Items.EMERALD), // icon (được copy phòng thủ)
    0,                            // slot 0..4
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
                0,
                "§7Mở cửa hàng vật phẩm",
                player -> CustomShopGui.open(player)
        ));
    }
}
```

Sau khi module được cài, chạy `/shopgui`: ô 1 tự động hiển thị Shop vừa đăng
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

## Shop VIP

`vip-rank` là Shop nội bộ đăng ký sẵn ở slot `1` khi module khởi tạo, idempotent
khi reload. Module khác không thể ghi đè ID này, không thể chiếm slot khi Shop
VIP đang hoạt động và không thể hủy đăng ký Shop VIP. Toàn bộ GUI, giá Point,
quyền lợi rank, cơ chế mua và tích hợp RankManager của Shop VIP được giữ
nguyên.

## Kiểm thử

Chạy:

```sh
./gradlew :rankquest-shop:test
./gradlew build
```

Test của module bao gồm: đăng ký/hủy, trùng ID, trùng slot, slot ngoài 0..4,
bảo vệ Shop VIP, idempotent reload, snapshot bất biến và copy icon phòng thủ.
