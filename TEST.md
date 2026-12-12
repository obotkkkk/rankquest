# RankQuest — BẢN TEST (9 mod + resource pack)

Mod đã tách thành **9 mod riêng**, mỗi mod 1 file jar (dễ sửa, dễ bật/tắt từng phần).
Bản này: mod load, quyền, SQLite, **skin kiếm + skin giáp hoạt động thật**.
Logic Point/quest/rank/TOP/gacha **chưa có** (lệnh chỉ in thông báo phase).

## 1. File cần dùng

| File | Dùng cho | Ghi chú |
|---|---|---|
| `dist/mods/rankquest-core-1.0.0.jar` | **bắt buộc** | chứa SQLite, config, quyền, API |
| `dist/mods/rankquest-quest-*.jar` | nhiệm vụ | P2/P8 |
| `dist/mods/rankquest-rank-*.jar` | rank + vé | P3 |
| `dist/mods/rankquest-top-*.jar` | TOP + mùa giải | P4 |
| `dist/mods/rankquest-gacha-*.jar` | vòng quay | P5 |
| `dist/mods/rankquest-cosmetic-*.jar` | skin + magicshop | **dùng để test skin** |
| `dist/mods/rankquest-achievement-*.jar` | thành tựu | P7 |
| `dist/mods/rankquest-admin-*.jar` | dashboard | P10 |
| `dist/mods/rankquest-rsp-*.jar` | sinh resource pack | P9 |
| `dist/RankQuest_ResourcePack.zip` | client `resourcepacks/` | 16 skin, 19 KB |
| `dist/sha1.txt` | nếu phát pack qua server | |

Chỉ cần `core` là hệ thống chạy; các mod khác cài thêm mới có phần đó.
Không cài `cosmetic` thì không có `/magicshop` và `/rq test give`.

## 2. Yêu cầu môi trường

- Minecraft Java **1.21.11**
- Fabric Loader **0.20.1+**
- Fabric API **0.141.7+1.21.11**
- Java **21**
- `online-mode=false` (mod lưu dữ liệu theo **tên người chơi**)

## 3. Cài đặt

1. Copy `dist/mods/*.jar` (core + các phần muốn dùng) vào `mods/` của server.
2. Khởi động server. Log phải có:
   ```
   [RankQuest] config: N admin, M bot
   [RankQuest] da chay migration v1
   [RankQuest] SQLite san sang: ./config/rankquest/rankquest.db (schema v1)
   [RankQuest] core khoi dong xong
   [RankQuest] module <tên> da nap     <- 1 dòng cho mỗi mod đã cài
   ```
3. Kiểm tra `config/rankquest/config.json` + `config/rankquest/rankquest.db` được tạo.
4. Client: Options → Resource Packs → thêm `RankQuest_ResourcePack.zip` → bật.

## 4. Test A — lệnh theo từng mod (mọi player)

| Lệnh | Cần mod | Kết quả mong đợi |
|---|---|---|
| `/huongdan` | core | 9 dòng hướng dẫn |
| `/balance` `/point` | core | **§7Point của bạn: §e<số>** (thật, P1) |
| `/pay <tên> <số>` | core | chuyển Point cho người khác (1 transaction 2 chiều) |
| `/me` | core | hồ sơ: tên + Point thật |
| `/quest` | quest | **mở GUI 36 nhiệm vụ hôm nay** (P2) |
| `/quest active` | quest | danh sách quest đang làm + tiến độ |
| `/quest weekly` | quest | `P8` |
| `/rank` | rank | **mở GUI rank** (6 hàng, viền kính, 28 rank/trang, nút lui/sang trang, kho rank, vé, đóng) |
| `/rank list <trang>` | rank | bảng chữ 160 rank (dự phòng khi không mở được GUI) |
| `/rank buy <id>` | rank | mua rank bằng Point (kiểm tra số dư, không mua trùng) |
| `/rank use <id>` | rank | đổi rank đang dùng (không mất rank cũ) |
| `/rank storage` | rank | kho rank đã sở hữu |
| `/rank create <tên>` | rank | tạo rank tự chọn bằng **1 vé** |
| `/ticket` | rank | xem số vé |
| `/top` `/top season` `/top history` | top | `P4` |
| `/gacha` | gacha | `P5` |
| `/magicshop` | cosmetic | `P6` |

Nếu cài đủ 9 mod mà một lệnh báo "Unknown command" → mod đó chưa nạp (xem log `module ... da nap`).

## 5. Test B — quyền admin & kinh tế Point (P1)

1. Nick thường chạy `/rq admin reload` → `§cBạn không có quyền quản trị RankQuest.`
2. `/op <nick>` rồi chạy lại → **vẫn bị chặn** (OP ≠ admin RankQuest).
3. Sửa `config/rankquest/config.json`:
   ```json
   { "bot": { "ds_bot": ["Bot1"] }, "admin": { "ten_admin": ["TenCuaBan"] } }
   ```
   Tên không cần đúng hoa/thường (mod tự trim + lowercase).
4. `/rq admin reload` → `§aĐã tải lại config: 1 admin, 1 bot.`
5. **Point** (admin hoặc console):
   ```
   /rq admin give TestPlayer 100     -> Đã cộng 100 Point cho testplayer. Số dư mới: 100
   /rq admin take TestPlayer 150     -> Không thực hiện được: Số dư không đủ (hiện có 100 Point)
   /rq admin set  TestPlayer 500     -> Số dư mới: 500
   /rq admin take TestPlayer 200     -> Số dư mới: 300
   ```
6. Vào game `/balance` với chính nick đó → thấy đúng số (300).
7. Restart server → `/balance` vẫn 300 (đã test: 300 → give 50 → 350).
8. Kiểm tra DB (`config/rankquest/rankquest.db`, schema **v2**):
   - `points_balance` có số dư
   - `transactions` ghi từng lần đổi (amount, balance_after, reason)
   - `economy_history`, `admin_audit_logs` (lần bị từ chối có `result=DENIED`, lần thất bại có `FAIL: ...`)

## 6. Test C — skin (quan trọng)

1. `/rq test skins` → in 16 skin (8 kiếm + 8 món giáp).
2. `/rq test give ma_kiem` → in lệnh, chép vào chat (cần OP):
   ```
   /give @s minecraft:netherite_sword[minecraft:item_model="rankquest:ma_kiem"]
   ```
3. **8 skin kiếm**: `ma_kiem` (tím) · `hac_kiem` (đỏ đen) · `kim_kiem` (vàng) · `bang_kiem` (băng)
   · `hoa_kiem` (cam lửa) · `loi_kiem` (tím lam sét) · `thien_kiem` (trắng bạc) · `huyet_kiem` (đỏ máu)
4. **Giáp** — mỗi món 1 lệnh, ví dụ giáp ngực bộ Thiên Sứ:
   ```
   /give @s minecraft:netherite_chestplate[minecraft:item_model="rankquest:thien_su_chestplate",minecraft:equippable={asset_id:"rankquest:thien_su"}]
   ```
   Bộ **Thiên Sứ** (`thien_su`) và **Vinh Quang** (`vinh_quang`), mỗi bộ đủ mũ / giáp ngực / quần / giày.
   Lấy 1 lệnh bằng `/rq test give thien_su_chestplate`.
5. Đổi skin **không** đổi chỉ số: vẫn là netherite, damage/độ bền/enchant giữ nguyên.

Nếu vẫn thấy hình vanilla: pack chưa bật, hoặc client khác bản. Pack hỗ trợ format **46–99**
(1.21.4 → 26.x), nên 1.21.11 chắc chắn load được.

## 7. Test D — nhiệm vụ ngày (P2)

1. `/quest` → mở chest GUI 6 hàng:
   - hàng đầu: §eTất cả§7 / §aDễ / §eTrung bình / §cKhó / §bĐang làm / §cĐóng
   - 36 nhiệm vụ/ngày, chia theo `dailyPerType`: KILL 3, MINE 3, FARMING 2, MOVE 2, JUMP 2 (mỗi độ khó).
   - **Không còn nhiệm vụ câu cá.** Có thêm **di chuyển (block)** và **nhảy (lần)**.
   - Tên nhiệm vụ đã **việt hoá** (vd "Đào 44 khối Quặng than", "Hạ gục 32 Cướp bóc").
2. Click 1 nhiệm vụ → nhận. **Nhiệm vụ đã nhận sẽ ẩn khỏi danh sách**;
   huỷ thì **hiện lại** trong danh sách. Tối đa **3** nhiệm vụ đang làm.
3. Làm đúng hành động (đào block / giết quái / câu cá / thu hoạch) → tiến độ tự tăng,
   nhiệm vụ chuyển trạng thái xong và **tự cộng Point** đúng 1 lần → `/balance` thấy tăng.
4. **Thanh tiến độ chỉ hiện khi đang làm đúng hành động** (đào đúng loại block / giết đúng quái / đi / nhảy):
   - hiện ra ngay khi có tiến độ, cập nhật liên tục trong **5 giây** kể từ lần tăng cuối,
   - quá 5 giây không tăng thì **tự tắt**,
   - nội dung: `Mô tả - 40/100 (40%)`, màu theo độ khó (xanh lá = dễ, vàng = trung bình, đỏ = khó), đủ 100% → xanh lá.
5. Làm xong → **thông báo cho toàn server**:
   `[RankQuest] <tên> đã hoàn thành nhiệm vụ <mô tả> và nhận <số> Point!`
   và riêng người chơi nhận dòng `+<số> Point`.
6. `/quest active` → **kính màu** theo trạng thái: 🟨 vàng = đang làm, 🟩 xanh lá = đã xong, 🟥 đỏ = quá hạn.
   Mỗi ngày được **huỷ tối đa 3 nhiệm vụ** (click vào nhiệm vụ vàng trong màn "Đang làm").
7. Reset **00:00 giờ Việt Nam**: nhiệm vụ cũ chuyển quá hạn, ngày mới sinh 36 nhiệm vụ mới.
8. Quá hạn (theo hạn 24h) → bị trừ Point theo độ khó (5 / 15 / 40), không âm số dư.
6. Admin:
   - `/rq quest preview` → in 36 nhiệm vụ hôm nay (console dùng được)
   - `/rq quest generate` → tạo lại 36 nhiệm vụ hôm nay
   - `/rq quest reset <player>` → xoá tiến độ quest của người đó
9. **Bot**: rank hiển thị là `[BOT]`; bot **không** mua/dùng/tạo rank, không nhận rank từ admin, không có vé
   và không được tính vào hệ thống rank (quest perk của bot = 0).
10. **Rank = quyền lợi cho nhiệm vụ**: rank càng cao càng được thêm
   `questSlots` (nhận thêm nhiệm vụ cùng lúc, tối đa 3+3=6), `cancelPerDay` (thêm lượt huỷ),
   `rewardBonusPct` (thưởng Point thêm tới +30%). Sửa trực tiếp trong `config/rankquest/ranks/ranks.json`.
   Tên rank dạng `✦ Tân Binh Sơ Cấp #I ✦` — **màu cổ điển 1 màu/nhóm** (xám → trắng → vàng → lam → lục → đỏ →
   tím → cam), nhóm cao **in đậm**, ký hiệu trang trí theo nhóm, bậc La Mã I–X. Không dùng RGB từng ký tự.
   12. **Mọi lần mua đều báo cho riêng người mua** (chat + actionbar): thành công (giá + số dư còn lại),
   thiếu Point (cần/đang có/còn thiếu), đã sở hữu, rank bị tắt, sai id, lỗi DB. Thất bại thì **ở lại màn xác nhận**.
11. Cấu hình nhiệm vụ: **một file duy nhất** `config/rankquest/quests/quests.json`
   - `settings`: `maxActive` (3), `slotsPerQuest` (5), `deadlineHours` (24), `rotationDays` (7),
     `cancelPerDay` (3), `dailyPerType` (số nhiệm vụ mỗi loại mỗi độ khó)
   - `templates`: 300 mẫu (5 loại × 3 độ khó × 20), sửa `amount`/`reward`/`enabled` trực tiếp
   - Danh sách nhiệm vụ của từng ngày được xuất ra `config/rankquest/quests/daily/<ngày>.json` để xem

## 8. Chưa có (đừng báo bug)

Rank, TOP/mùa, gacha, achievement, admin dashboard, kill message, nhiệm vụ tuần,
tự áp skin bằng lệnh. Thuộc P3–P11 trong `SPEC.md`.

## 8. Nếu lỗi, gửi lại

- `logs/latest.log` (đoạn từ `[RankQuest]`)
- MC / Fabric Loader / Fabric API / Java version
- Tên mod nào đã cài (có đủ 9 chưa)
- Ảnh chụp lúc lỗi + lệnh đã gõ

### /shopvip — vé tạo rank riêng (mới)

| Lệnh | Module | Việc |
|---|---|---|
| `/shopvip` | rank | mở shop VIP (1 mục: **TẠO RANK RIÊNG**) |
| `/shopvip list` | rank | bảng chữ 8 loại vé |
| `/khorank` | rank | kho rank (viết tắt của `/rank storage`) |

**8 loại vé** (`config/rankquest/tickets/tickets.json`, sửa + `/rq rank reload`):

| Vé | Alias | Giá (Point) | Slot nv | Huỷ/ngày | Thưởng | Tên tối đa |
|---|---|---|---|---|---|---|
| Vé Đồng | Gà Mờ | 8.000 | +1 | +1 | +5% | 12 |
| Vé Bạc | Tryhard | 35.000 | +1 | +1 | +10% | 14 |
| Vé Vàng | Cày Thuê | 150.000 | +2 | +2 | +15% | 16 |
| Vé Bạch Kim | Cá Mập | 500.000 | +2 | +2 | +20% | 16 |
| Vé Kim Cương | Noob Giàu | 1.500.000 | +3 | +3 | +25% | 18 |
| Vé Tinh Anh | Tinh Anh FF | 4.000.000 | +4 | +4 | +30% | 18 |
| Vé Cao Thủ | Cao Thủ FF | 9.000.000 | +4 | +4 | +40% | 20 |
| Vé Đại Cao Thủ | Đại Cao Thủ | 20.000.000 | +5 | +5 | +50% | 20 |

**Luồng dùng vé**: mua ở `/shopvip` → **vé là vật phẩm giấy trong túi** → **chuột phải** vào vé →
chat hiện yêu cầu nhập tên (2–N ký tự) → gõ tên trong chat (**hoặc gõ `huy`** để thoát, vé còn nguyên) →
tạo rank mang tên đó, prefix + chỉ số theo vé, **tự dùng luôn**, nằm trong `/khorank`.
Chat nhập tên không bị phát ra chat chung; hết 90s thì hết phiên (vé vẫn còn).
Rank tự tạo lưu ở bảng `custom_ranks` (migration v5), perk của vé có hiệu lực cho nhiệm vụ.

### Rank bổ sung (v4 bộ rank)
- Tổng **260 rank**: 160 rank theo nhóm/bậc + **100 rank nickname** do chủ server đưa
  (34 "đại gia" 580.000–6.000.000 Point, 32 "nghèo/hài" 1.000–175.000, 34 "biệt danh vui" 1.000–110.000).
- **Giá sàn 1.000 Point** (rank rẻ nhất `r001`).
- Prefix giữ nguyên mã màu gốc (§ thay cho &), ví dụ `§6§lĐạiGia§e§lSôngHồng`, `§8§lVuaHếtVàng`.
- File `ranks.json` lên `version: 4` → bản cũ tự backup thành `ranks-old-<time>.json`.

### Sửa lỗi GUI (quan trọng)
- Lỗi `IllegalArgumentException: Container size 27 is smaller than expected 54` khi mở `/shopvip` và màn
  xác nhận mua: menu giờ **tự chọn 9x1…9x6 theo kích thước container** (`typeFor(size)`), không hard-code 9x6.
