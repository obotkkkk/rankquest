# RankQuest Auction House

Module Auction House độc lập cho **Minecraft Fabric 1.21.11 / Java 21**, chuyển đổi từ
plugin [Auction-House](https://github.com/ElaineQheart/Auction-House) (GPL-3.0-only) sang
Fabric theo phong cách server RankQuest.

- `fabric.mod.json` license: **GPL-3.0-only** (tác phẩm phái sinh — giữ nguyên giấy phép và ghi nguồn gốc).
- Tích hợp **EconomyCoreApi** (không tự tạo Point), thuế đi qua **TaxService + routing 70/30** của Core.
- Giao dịch an toàn: idempotency key + atomic reserve + crash recovery (xem `CONVERSION.md`).

## Cài đặt

1. Bỏ `rankquest-auctionhouse-*.jar` vào `mods/` cùng `rankquest-core` (bắt buộc) và `fabric-api`.
2. **Không chạy cùng Auction House cũ trong `rankquest-shop`** — cả hai đăng ký `/ah`,
   lệnh nào khởi tạo trước sẽ thắng, lệnh kia bị bỏ qua. Chọn một trong hai.
3. Khởi động server lần đầu → tự sinh:
   - `config/auctionhouse/config.json` — giá min/max, số listing, thời hạn, phí, thuế.
   - `config/auctionhouse/blacklist.json` — item cấm bán theo item-id / component / từ khóa tên.
   - Bảng DB `auction_listings`, `auction_transactions`, `auction_pending_items`,
     `auction_pending_payments`, `auction_player_limits`, `auction_settings` (SQLite, migration tự chạy).

## Lệnh người chơi

| Lệnh | Tác dụng |
| --- | --- |
| `/ah` | Mở GUI chợ 6×9 (phân trang, tìm kiếm, sắp xếp, kho chờ, lịch sử) |
| `/ah sell <giá> [số lượng]` | Bán vật phẩm đang cầm — giá hỗ trợ `4.2k`, `1.5M`, dấu phẩy `23324,23` |
| `/ah search <từ khóa>` | Tìm theo tên vật phẩm / loại / người bán (không phân biệt hoa thường) |
| `/ah listings` | Vật phẩm của tôi — **chuột phải** để huỷ bán |
| `/ah collect` | Kho chờ nhận (hết hạn / bị huỷ / bị admin gỡ / túi đầy) |
| `/ah history` | Lịch sử mua + bán (giá, thuế, phí, tiền thực nhận) |

Trong GUI: nút 🔍 xoá tìm kiếm, nút ⇅ đổi sắp xếp (giá ↑↓, mới nhất, sắp hết hạn, số lượng),
mỗi listing click để mở **GUI xác nhận mua** (hiện giá, thuế, người bán, thời hạn).

## Lệnh admin

| Lệnh | Tác dụng |
| --- | --- |
| `/rq ahadmin reload` | Nạp lại config + blacklist (không mất listing đang mở) |
| `/rq ahadmin info <player>` | Listing đang mở + 10 giao dịch gần nhất (chỉ player online) |
| `/rq ahadmin remove <listing_id>` | Gỡ listing — **vật phẩm luôn trả về kho chờ nhận của người bán** |
| `/rq ahadmin blacklist add/remove <item_id>` | Cấm/bỏ cấm item (runtime; lưu vĩnh viễn bằng cách sửa `blacklist.json`) |

Quyền admin dùng hệ thống phân quyền Core (`rankquest.admin` / op).

## Cấu hình chính (`config/auctionhouse/config.json`)

| Khóa | Mặc định | Ý nghĩa |
| --- | --- | --- |
| `max_listings_default` | 10 | Số listing tối đa mỗi người |
| `max_listings_op` | 20 | Trần cho admin/op |
| `default_expiration_hours` | 48 | Thời hạn listing |
| `min_price` / `max_price` | 100 / 100.000.000 | Khung giá |
| `listing_fee` + `listing_fee_percent` | 0 | Phí đăng bán cố định + % theo giá |
| `transaction_tax_category` | `auction_fee` | **Danh mục thuế của Core** dùng cho giao dịch mua |
| `offline_payout` | true | Người bán offline vẫn nhận tiền (TransactionService ghi DB trực tiếp) |
| `pending_payment_timeout_seconds` | 90 | Sau crash, listing treo được trả về "đang bán" |
| `announce_new_listing` | true | Thông báo khi có vật phẩm mới đăng bán |

## Blacklist & chống lách luật

`blacklist.json` chặn theo 3 lớp, **kiểm tra lại server-side trước khi nhận item và trước khi giao item**:

1. `blocked_item_ids` — theo id (`minecraft:dirt`).
2. `blocked_components` — item mang **custom data component** với key liệt kê sẽ bị cấm.
   Mặc định `gp:item_type` → chặn **Pet Key soulbound** và **Thẻ Point** của module GachaPet.
   **Đổi tên / sửa lore KHÔNG xoá được component** nên không thể lách.
3. `blocked_name_keywords` — từ khoá trong tên hiển thị.

Ngoài ra: tự chặn item có custom tag chứa UUID chủ sở hữu (`blocked_uuid_locked`),
item quản trị (`block_admin_items`).

**Adapter cho module khác:** module khác có thể đăng ký quy tắc cấm giao dịch:

```java
AuctionHouseMod.blacklist().registerRule(new AhBlacklist.TradeRule() {
    public String ruleId() { return "my-module"; }
    public boolean blocks(ItemStack stack) { return stack.is(Items.MY_LOCKED_ITEM); }
});
```

## Luồng tiền (qua EconomyCoreApi)

```
Mua: buyer --(price)--> seller        taxCategory = auction_fee, taxSide = receiver
                                      thuế tự routing 70% quỹ server / 30% burn (theo Core)
                                      Pet giảm thuế áp dụng nếu category được phép
Đăng bán: seller --(fee)--> quy server  category = none (phí dịch vụ), idempotency "ah-fee:<id>"
```

Không tự tạo Point, không tự trừ balance — mọi thứ qua `RankQuestAPI.transactions()`.
