# rankquest-customshop (ví dụ tích hợp Shop Hub API)

Đây là module ví dụ tối thiểu, **không được include mặc định** trong build chính.
Nó chỉ phụ thuộc API công khai của `rankquest-shop`, không sửa bất kỳ dòng nào
trong `rankquest-shop`.

## Cách dùng thử trong repo này

```sh
cp -r examples/rankquest-customshop modules/customshop
```

Thêm vào `settings.gradle` trong `optionalModules`:

```groovy
'customshop': 'rankquest-customshop',
```

Rồi build và chạy server/dev:

```sh
./gradlew :rankquest-customshop:build
```

Khi vào game, chạy `/shopgui`. Ô 1 sẽ hiển thị **Shop vật phẩm** do module này
đăng ký. Click vào ô đó, module tự mở GUI riêng của nó.

## Nội dung

- `RankQuestCustomShop.java` – lấy `RankQuestShop.getRegistry()`, kiểm tra
  `hasShop("customshop")` để tránh trùng khi reload, rồi đăng ký `ShopEntry` ở
  slot `0`.
- `CustomShopGui.java` – GUI server-side riêng của module ví dụ (rương 3 hàng,
  chặn lấy item/shift-click/drag, chỉ nút Đóng và nút quay lại `/shopgui`).
- `build.gradle` – dependency `implementation project(':rankquest-shop')`.
- `src/main/resources/fabric.mod.json` – khai báo phụ thuộc `rankquest-shop`.

Xem tài liệu API đầy đủ tại [`modules/shop/README.md`](../../modules/shop/README.md).
