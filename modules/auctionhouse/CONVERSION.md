# Báo cáo chuyển đổi: Auction-House (Spigot/GPL-3.0) → rankquest-auctionhouse (Fabric)

Nguồn tham chiếu: https://github.com/ElaineQheart/Auction-House — bản 1.5.x cho Spigot/Paper 1.21.x,
license **GPL-3.0-only**. Module này là tác phẩm phái sinh theo GPL-3.0: code viết mới cho
Fabric + RankQuest Core, giữ nguyên giấy phép và nguồn gốc trong `fabric.mod.json`.
**Không copy trực tiếp code Bukkit/Paper** — logic được thiết kế lại trên Fabric API + Core services.

## 1. Đối chiếu chức năng gốc → module Fabric

| Chức năng plugin gốc | Module Fabric | Ghi chú |
| --- | --- | --- |
| `/ah` mở GUI chợ | ✅ GUI 6×9 `AhGui` (CoreMenu read-only, slot action) | Đặt hàng qua bàn phím click slot như GUI server khác |
| Đăng bán `/ah sell <giá> [số lượng]` | ✅ `AhManager.sellHeld` — nhận item **sau khi** listing tạo xong | Hỗ trợ `4.2k` / `1.5M` / dấu phẩy VN |
| `/ah bid` (đấu giá kiểu bid) | ❌ Không chuyển — spec của server chỉ yêu cầu BIN | Thiết kế lại sau nếu cần |
| GUI xác nhận khi click item | ✅ `AhGui.openConfirm` (3×9: preview + thông tin + xác nhận/huỷ) | Hiện giá, người bán, thời hạn |
| Tìm kiếm theo tên/loại/người bán | ✅ `/ah search` + nút 🔍, SQL LIKE, không phân biệt hoa/thường | Giữ filter khi chuyển trang |
| Sắp xếp | ✅ NEWEST / PRICE_ASC / PRICE_DESC / EXPIRING / QUANTITY_DESC | Gốc: "recent, price, expiry" |
| Phân trang | ✅ Trang trước/sau + "trang x/y", giữ search/sort | |
| Vật phẩm của tôi + huỷ bán | ✅ `/ah listings` + chuột phải huỷ, item về kho chờ | Gốc: tab "your auctions" |
| Lịch sử giao dịch | ✅ `/ah history` GUI + bảng `auction_transactions` | Gốc chỉ log, không có GUI lịch sử — mở rộng |
| Kho chờ nhận (expired/cancelled) | ✅ `/ah collect` — nhận từng item, nhận lại **1 lần duy nhất** | Gốc: claim box tương tự |
| Item hết hạn tự hoàn | ✅ `AhRepository.expireOverdue` chạy mỗi 30s + khi player join | |
| `sold-message` thông báo 2 bên | ✅ Thông báo buyer + seller (nếu online) | |
| `auction-announcements` | ✅ Config `announce_new_listing` | Toggle `/ah announce` chưa làm |
| Auto-collect tiền | ✅ Theo mặc định — tiền chuyển **ngay** qua TransactionService, offline vẫn nhận | Gốc dùng pending payment, ở đây Core ghi DB trực tiếp |
| Thuế % | ✅ Qua **TaxService của Core** (`transaction_tax_category`), KHÔNG tính 2 lần, routing 70/30 | Gốc tự tính 1% |
| Phí đăng bán | ✅ `listing_fee` + `listing_fee_percent`, qua TransactionService | |
| `default-max-auctions` + auction-slots theo permission (vip/mvp) | ⚠️ `max_listings_default` / `max_listings_op` | Đổi key theo rank là việc của module rank; hiện trần theo admin/op |
| `auction-setup-time` (delay 30s) | ❌ Bỏ — listing xuất hiện ngay | Tránh phức tạp trạng thái trung gian |
| Blacklist | ✅ 3 lớp (item-id / **component** / từ khoá tên) + adapter `TradeRule` cho module khác | Mạnh hơn gốc (chặn soulbound theo component) |
| `/ah ban` / `/ah pardon` | ⚠️ DB `auction_player_limits` + `isBanned` sẵn; lệnh ban/pardon chưa lộ ra — dùng SQL hoặc thêm sau | |
| `/ah admin` GUI gỡ listing | ✅ `/rq ahadmin remove <id>` (luôn trả item về kho người bán) | Lệnh thay GUI admin |
| `/ah blacklist add/undo` | ✅ `/rq ahadmin blacklist add/remove <item_id>` | |
| `partial-selling` (mua một phần) | ❌ Không chuyển — spec không yêu cầu | |
| `use-adventure-text-minimessages` | ❌ Không áp dụng — dùng §-code chuẩn server | |
| NPC / display entity | ❌ Không áp dụng | |

## 2. Kiến trúc & an toàn giao dịch (spec XI)

- **Reserve atomic:** `UPDATE ... WHERE listing_id=? AND status='open'` — 2 người mua cùng lúc, đúng 1 người thắng (`AhRepositoryTest.reserveIsAtomicSecondBuyerGetsSold`).
- **Idempotency:** mua dùng key `ah-buy:<listing>:<buyerUUID>` (TransactionService của Core chặn trùng ở tầng ledger + `auction_transactions.transaction_id` UNIQUE ở tầng module — replay không ghi 2 dòng, `finalizePurchaseIsIdempotentByTransactionId`).
- **Không mất tiền:** thanh toán fail → `reopenListing` trả listing về "open" (`failedPaymentReopensListing`).
- **Không mất item:** mọi đường (huỷ/hết hạn/admin gỡ/túi đầy) đều ghi `auction_pending_items` với `claim_key` UNIQUE — không nhân bản, không biến mất (`expirySendsItemToSellerPendingBox`, `cancelReturnsItemOnceAndCollectIsSingleShot`, `adminRemoveReturnsItemToSeller`).
- **Crash recovery:** `reconcile()` mỗi 30s + khi player join — listing `pending_payment` quá `pending_payment_timeout_seconds` được trả về "open"; scan lại lúc server start.
- **Server-authoritative:** giá từ lệnh client được parse/validate lại server; item serialize bằng `ItemStack.CODEC` + RegistryOps (giữ **toàn bộ** data components: enchant, custom name, lore, durability) và decode lại khi giao — client không thể giả mạo.
- **Không ghi DB mỗi tick:** chỉ ghi khi có thao tác; reconcile chạy 30s/lần.

## 3. Báo cáo kiểm thử (Phase 5)

Gradle: `./gradlew :rankquest-auctionhouse:build` — **BUILD SUCCESSFUL**, JAR
`rankquest-auctionhouse-1.10.0.jar` (75 KB).

**17/17 test PASS** (JUnit + SQLite thật trong `/tmp`):

| Suite | Test | Che phủ |
| --- | --- | --- |
| AhEngineTest | 5 | parse `4.2k/1.5M/23324,23`, khung giá, giới hạn listing, phí cố định+%, idempotency key |
| AhBlacklistPureTest | 4 | chặn component dù **đổi tên**, chặn item-id, từ khoá tên, adapter TradeRule đăng ký/gỡ |
| AhRepositoryTest | 8 | giới hạn 10 listing, **reserve atomic 2 buyer**, tự-mua bị chặn, idempotency finalize, reopen sau lỗi thanh toán, hết hạn→kho (không nhân đôi), huỷ+collect 1 lần, admin remove trả item, search/sort/paging |

Chưa kiểm thử trên server thật (cần chạy trong game): hiển thị GUI 2 client đồng thời,
relog giữa giao dịch, item với enchant/features đặc biệt — liệt kê trong "Bước tiếp theo".

## 4. Việc chưa làm / cần làm tiếp

- Lệnh `/ah ban`, `/ah pardon`, `/ah announce` toggle (DB sẵn sàng, chỉ thiếu command).
- GUI admin duyệt listing (hiện chỉ có lệnh `remove`).
- Đấu giá kiểu bid của plugin gốc (nếu server muốn).
- Kiểm thử in-game đầy đủ trên server thật.
- Rank-based slots: cắm vào module rank qua `TradeRule`/config thay vì hardcode.
