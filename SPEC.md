# RANKQUEST — MASTER PROMPT v4 (Fabric 1.21.11, server-side)

## 0. VAI TRÒ & MỤC TIÊU

Bạn là Senior Minecraft Fabric Developer (server internals, Java 21, Mixin, Brigadier, Inventory GUI,
Data Components, resource pack engineering, performance).

Mục tiêu: triển khai **RankQuest** thành mod Fabric server-side hoàn chỉnh, build thật, test thật.

Quy tắc thi hành:
- Không skeleton, không code minh họa, không API giả, không bỏ qua compile error.
- Làm theo **phase** (mục 12). Cuối mỗi phase: build + test + báo PASS/FAIL. Phase chưa xanh thì không sang phase sau.
- Không tuyên bố build/test thành công nếu chưa chạy lệnh thật và đọc output thật.
- Không rõ API/version → dừng, kiểm tra source/mappings thật, hoặc hỏi. Không suy đoán.

## 1. LUẬT BẤT BIẾN (vi phạm = fail)

| ID | Luật |
|---|---|
| I1 | Server-side only. Người chơi không phải cài mod client. |
| I2 | Không thay đổi gameplay ngoài các tính năng được yêu cầu. Combat vanilla giữ nguyên. |
| I3 | OP **không** tự động là admin RankQuest. Chỉ allowlist trong config, hoặc console. |
| I4 | Chỉ một loại tiền tệ: Point. Không tạo Money riêng. |
| I5 | Cosmetic không đổi damage, attack speed, durability, enchantment, tên item, ItemStack Data Components. |
| I6 | Không ghi đè asset/config của mod khác (đặc biệt mod phân phối resource pack). |
| I7 | Không trao thưởng trùng (quest, achievement, TOP, season, gacha). |
| I8 | Không mất dữ liệu khi crash/restart, kể cả crash giữa transaction. |
| I9 | Không block server tick. Không query DB trên server thread. Không thread không giới hạn. |
| I10 | Không báo xong khi chưa build + test thật. |
| I11 | Không đổi version dependency ở mục 2 khi chưa được duyệt. |
| I12 | Text hiển thị cho người chơi: 100% tiếng Việt. Tên lệnh giữ ASCII không dấu. |
| I13 | Offline-mode, định danh người chơi = **tên** (chuẩn hóa COLLATE NOCASE). Không dùng UUID làm khóa. |

## 2. ENVIRONMENT (đã verify 2026-12-06 — nguồn: Fabric meta, Mojang piston-meta, maven.fabricmc.net, fabric-example-mod branch `1.21.11`)

| Thành phần | Giá trị | Nguồn / ghi chú |
|---|---|---|
| Minecraft Java | `1.21.11` | release 2025-12-09, javaVersion 21 (`java-runtime-delta`) |
| Java | **21** | toolchain + `release = 21` |
| Fabric Loader | `0.20.1` | meta.fabricmc.net loader/1.21.11 → 0.20.1 stable |
| Fabric API | `0.141.7+1.21.11` | mới nhất cho 1.21.11 (con 0.141.3 từ 2026-02, cũ) |
| Fabric Loom | `1.19.7` | 1.19.x là dòng stable hiện tại; 1.14.4 tồn tại nhưng lỗi thời |
| Gradle | `9.8.2` (wrapper) | đúng bản template chính thức cho 1.21.11 |
| Mappings | Official Mojang (`loom.officialMojangMappings()`) | |
| Target | Dedicated server (server-side only) | |

> Lưu ý phiên bản: bản release mới nhất của Minecraft hiện là `26.3`; `1.21.11` là bản cũ hơn (~1 năm).
> Nếu đổi sang dòng 26.x thì phải verify lại toàn bộ bảng này — không tự đổi.

**Build machine phải có JDK 25** (Loom 1.19.7 yêu cầu JVM ≥ 25 để chạy Gradle):
Java 21 chỉ là **target compile** (`release = 21`), không đủ để chạy `./gradlew build`.
Đã thử trên Debian chỉ có JDK 21 → fail: `Dependency requires at least JVM runtime version 25`.
Máy yếu/không có JDK 25 → build trong GitHub Codespace (máy mạnh, đã có JDK 25 sẵn).

**Thay đổi API build quan trọng (Loom 1.19):** plugin id đã đổi thành
`net.fabricmc.fabric-loom-remap` (id `fabric-loom` cũ + artifact `fabric-loom` 1.19.7 vẫn tồn tại nhưng
không phải cấu hình template chuẩn). Dùng đúng như dưới đây.

`gradle.properties`
```properties
org.gradle.jvmargs=-Xmx2G
org.gradle.parallel=true
org.gradle.configuration-cache=true
minecraft_version=1.21.11
loader_version=0.20.1
loom_version=1.19.7
fabric_api_version=0.141.7+1.21.11
version=1.0.0
group=com.rankquest
```

`build.gradle`
```groovy
plugins { id 'net.fabricmc.fabric-loom-remap' version "${loom_version}" }

dependencies {
    minecraft "com.mojang:minecraft:${project.minecraft_version}"
    mappings loom.officialMojangMappings()
    modImplementation "net.fabricmc:fabric-loader:${project.loader_version}"
    modImplementation "net.fabricmc.fabric-api:fabric-api:${project.fabric_api_version}"
}

tasks.withType(JavaCompile).configureEach { it.options.release = 21 }
java { sourceCompatibility = JavaVersion.VERSION_21; targetCompatibility = JavaVersion.VERSION_21 }
```

Mod là **server-side only** → không dùng `splitEnvironmentSourceSets()`, không tạo source set client.
`fabric.mod.json`: `"environment": "server"`, entrypoint chỉ `main`, mixin config environment `server`,
`depends`: `fabricloader >=0.20.1`, `minecraft ~1.21.11`, `java >=21`, `fabric-api *`.

```
mod name : RankQuest
mod id   : rankquest
package  : com.rankquest
```

### GATE 0 — bắt buộc trước khi viết code
1. Bảng trên đã verify; agent **không** đổi version. Nếu build báo thiếu artifact → STOP, báo cáo, chờ duyệt.
2. Xác minh API thật sẽ dùng (đọc source/mappings trong dependency đã resolve, không đoán): Brigadier,
   `CommandRegistrationCallback`, Data Components, `DamageSource` / death message, server-side Inventory GUI
   (`ScreenHandler` + mở bằng custom handler, không cần client mod), server resource pack push,
   scheduler/async của Fabric, `ServerLifecycleEvents`.
3. Liệt kê danh sách API đã xác minh (đưa vào báo cáo bàn giao).
4. Bước cuối GATE 0: `./gradlew clean build` trên project rỗng phải xanh trước khi viết feature.

## 3. CONFIG & PHÂN QUYỀN

`config/rankquest/config.json` (gốc, các module có thể tách file nhưng reload/validate thống nhất):

```json
{
  "bot":   { "ds_bot": [] },
  "admin": { "ten_admin": [] }
}
```

**Môi trường vận hành: offline-mode (`online-mode=false`) → định danh người chơi là TÊN, không phải UUID.**

- Khóa người chơi = `player_name` (trim + lowercase, `COLLATE NOCASE`) trong toàn bộ DB, cache, config,
  lệnh admin, audit log. **Không** dùng `Player.getUUID()` làm khóa (offline UUID phụ thuộc tên và đổi khi
  đổi tên) — có thể lưu `last_uuid` chỉ để tham khảo, không dùng để join/lookup.
- Luôn hiển thị tên theo `getName()` thực tế của session; so khớp thì theo dạng chuẩn hóa.
- Admin allowlist: so theo tên trong `admin.ten_admin` (không phân biệt hoa/thường).
- Console luôn được phép quản trị.
- Kiểm tra quyền ở **server-side, tại thời điểm thực thi** — không chỉ ẩn command/nút GUI.
- Bot trong `bot.ds_bot`: so theo tên; không nhận quest, không vào TOP, không nhận thưởng TOP, không bị phạt quest.
- **Hệ quả bắt buộc xử lý**: player đổi tên = một người mới trong DB. Phải có
  `/rq admin rename <tên_cũ> <tên_mới>` (đổi khóa trong mọi bảng, có transaction + audit log) để admin
  cứu dữ liệu, và ghi cảnh báo này trong README.

### Lệnh người chơi (mọi player, không cần allowlist)
`/me` `/point` `/balance` `/quest` `/top` `/rank` `/gacha` `/ticket` `/magicshop` `/huongdan`

### Lệnh quản trị (chỉ admin allowlist + console)
```
/rq admin reload|give|take|set|gui
/rq quest generate|reset|add|remove|preview
/rq rank create|delete|setprice|give|remove
/rq top reset|reward
/rq bot add|remove|list
/rq cosmetic reload|validate
/rq resourcepack build|validate
```
Bổ sung: `/quest weekly`, `/quest weekly active`, `/quest active`, `/top season`, `/top history`.

## 4. KINH TẾ POINT

- Một currency duy nhất: Point, lưu theo tên người chơi (khóa chuẩn hóa, xem mục 3).
- Nguồn chi: mua rank, mua vé, mua cosmetic. Nguồn thu: thưởng quest, thưởng TOP, thưởng achievement.
- Bắt buộc: chống giao dịch trùng (idempotency key), chống số dư âm, an toàn khi đồng thời,
  mọi thay đổi số dư đi qua một API duy nhất có transaction + ghi `transaction` history.

## 5. DATA MODEL (SQLite, ưu tiên)

Versioned migration, không xóa dữ liệu cũ khi nâng version, backup + recovery.

Bảng: `players`, `points_balance`, `transactions`, `player_ranks`, `server_ranks`, `custom_ranks`,
`cosmetics_owned`, `tickets`, `quest_templates`, `player_quests`, `player_quest_progress`,
`quest_completion_history`, `daily_quest_rotation_history`, `weekly_quest_templates`,
`weekly_player_quests`, `achievement_definitions`, `player_achievements`, `achievement_rewards`,
`top_stats`, `top_rewards`, `top_seasons`, `season_leaderboards`, `season_reward_history`,
`gacha_history`, `admin_audit_logs`.

Yêu cầu chung: FK + index hợp lý, `player_name` (COLLATE NOCASE) là khóa người chơi,
prepared statements, batch writes,
transaction cho mọi thay đổi Point/thưởng, unique constraint chống thưởng trùng.

## 6. MODULE

### 6.1 Profile — `/me`
GUI: tên, Point, rank đang dùng, tổng quest hoàn thành, Mining, Kill, Online, Farming, hạng TOP, kho rank.
Kho rank: mọi rank đã sở hữu; click → thông tin, nguồn sở hữu, quyền lợi, chọn sử dụng.
Đổi rank **không** mất rank cũ. Có mục Achievement (xem 6.12).

### 6.2 Daily Quest — `/quest`
- **36 quest/ngày**, chia đều 3 độ khó × 4 loại (KILL, MINE, FISHING, FARMING) = 3 mỗi ô:

| Độ khó | KILL | MINE | FISHING | FARMING | Tổng |
|---|---:|---:|---:|---:|---:|
| Dễ | 3 | 3 | 3 | 3 | 12 |
| Trung bình | 3 | 3 | 3 | 3 | 12 |
| Khó | 3 | 3 | 3 | 3 | 12 |

  (Đây là chuẩn duy nhất — không dùng cách chia 6 nhóm nữa.)
- Mỗi player tối đa **3 quest active**. Quest có slot giới hạn, ai nhận trước được trước.
- Mỗi quest: tiến độ, deadline, thưởng Point, slot còn lại, trạng thái.
- Trễ hạn → trừ Point theo config. Người **chưa nhận** quest không bị phạt.
- GUI: danh sách theo độ khó, nhận quest, quest đang làm, quest hoàn thành.

### 6.3 Weekly Quest — `/quest weekly`, `/quest weekly active`
- 4 loại: KILL, MINE, FISHING, FARMING; mục tiêu dài hạn hơn daily.
- Reset thứ Hai 00:00 `Asia/Ho_Chi_Minh`. Tiến độ lưu cả khi offline.
- Không chiếm 3 slot daily. Số quest weekly nhận đồng thời: configurable.
- Thưởng cao hơn daily, config riêng theo độ khó; có thể thêm item / vé gacha / cosmetic.
  Không tạo nguồn Point vô hạn, không phá cân bằng kinh tế.
- Trạng thái: chưa nhận / đang làm / hoàn thành / hết hạn. Không thưởng 2 lần. Lưu lịch sử.

### 6.4 Anti-repeat Quest Generator
- Pool mẫu: ≥ 20 mẫu cho mỗi ô (độ khó × loại), ≥ 12 nhóm, mỗi mẫu có ID duy nhất;
  admin thêm/sửa/tắt/xóa qua config.
- Chọn có kiểm soát: ưu tiên mẫu chưa xuất hiện gần đây, lưu history ID đã dùng,
  tránh cùng ngày có quest cùng mục tiêu + cùng hành động chỉ khác số lượng
  (vd. "Đào 100 Stone / 200 Stone / 300 Stone").
- Cooldown chống lặp: configurable, mặc định 7 ngày.
- Không đủ mẫu hợp lệ → dùng mẫu cũ nhất trong nhóm, **không** tạo quest lỗi.
- Feasibility check trước khi phát: block/item/entity hợp lệ, mục tiêu được bật trong config,
  thưởng hợp lệ, bỏ qua template bị disable. Không tạo đủ 36 → ghi log rõ.
- Admin: preview 36 quest ngày mai, tạo lại preview, xem history, tắt template,
  reload template **không** làm mất tiến độ người chơi đã nhận.

### 6.5 Rank — `/rank`
Hai danh mục: **Rank server** (admin tạo) và **Rank tự tạo** (bằng vé).

Rank server: id, tên, giá Point, prefix, suffix, màu, mô tả, quyền lợi.
Luồng mua: chọn → thông tin → giá → số dư → xác nhận/hủy → kiểm tra số dư lại → trừ Point → lưu kho.
Không mua trùng.

Rank tự tạo (vé): nhập tên, chọn màu theo config, preview, xác nhận, lưu kho.
Cấm cấp quyền OP/admin qua rank tự tạo.

### 6.6 Cosmetic entitlement
Phân biệt nguồn sở hữu: mua từ server / tạo bằng vé / admin cấp / mở khóa bằng vé-hoặc-thưởng.
Chỉ rank/cosmetic có entitlement hợp lệ mới mở khóa cosmetic tương ứng.
Cấm: người chơi tự nhận cosmetic bằng cách nhập tên rank.

### 6.7 TOP & Season — `/top`, `/top season`, `/top history`
- 4 bảng: Online (AFK không tính), Kill, Mine, Farming. Mỗi bảng thưởng riêng, mặc định 100/50/25 Point.
- Daily: reset hàng ngày, lưu lịch sử, chống thưởng trùng. Lọc bot.
- Season: name, id, start, end, status, thưởng từng vị trí từng bảng, auto mở mùa mới.
  Mặc định 30 ngày, admin đổi được. Dữ liệu riêng theo mùa, TOP hiện tại ≠ TOP mùa.
  Có thể thêm cosmetic/title giới hạn mùa.
- Kết thúc mùa: khóa dữ liệu → chốt hạng → xác định người nhận → trao thưởng bằng transaction
  an toàn → lưu history → mở mùa mới nếu cấu hình. Không xóa mùa cũ, không thưởng trùng.
- GUI: TOP hiện tại, TOP mùa đang chạy + thời gian còn lại + thưởng từng hạng, history mùa cũ.

### 6.8 Gacha — `/gacha`
- Hệ số: x0, x2, x5, x6, x10. Hệ số thấp xuất hiện nhiều hơn. Tỷ lệ công khai + cấu hình được.
- Quay bằng **vé** kiếm từ gameplay. Cấm cược Point, cấm mua lượt bằng tiền.
- Server chốt kết quả **trước** animation. Có nút dừng thủ công; tự dừng sau 30s; dừng không đổi kết quả.
- Âm thanh bắt đầu + kết quả. Không nhận thưởng nhiều lần. Lưu history.

### 6.9 Weapon Cosmetics + Kill Message
Loại: kiếm, rìu, cung, nỏ, công cụ, giáp.
Áp dụng cosmetic phải giữ nguyên: damage, attack speed, durability, enchantment, tên, Data Components,
khả năng enchant tiếp, toàn bộ cơ chế chiến đấu.

Kill message: mẫu riêng cho từng cosmetic, hỗ trợ màu, nhiều mẫu, bật/tắt bằng config, có thể quay về
message vanilla, không spam, không nội dung phản cảm/gây hiểu nhầm.
Phải xử lý đúng: player kill, mob kill, projectile kill, damage source, người gây sát thương cuối cùng,
trường hợp không có killer hợp lệ. **Cấm** thay thế death message toàn server thiếu kiểm soát.

### 6.10 Magic Shop — `/magicshop`
Tab: Weapon Cosmetics, Armor Cosmetics, Effects, Special Cosmetics.
Hiển thị tên, mô tả, giá, điều kiện mở khóa, trạng thái sở hữu. Chỉ cosmetic, không OP.

### 6.11 Vé (Ticket)
- Vé là **vật phẩm ảo** lưu theo tên người chơi, dùng cho: quay gacha, tạo rank tự tạo.
- Nguồn vé: mua bằng Point (giá trong config), thưởng quest daily/weekly, achievement, TOP/mùa, admin give.
- GUI kho vé: số lượng, nút mua (xác nhận + trừ Point theo luồng an toàn mục 4), lịch sử tiêu vé.
- Cấm: bán vé bằng tiền thật, cược Point để quay, chuyển nhượng vé giữa người chơi.

### 6.12 Achievement
- Nhóm: KILL, MINE, FISHING, FARMING, QUEST.
- Cấp: Bronze / Silver / Gold / Diamond, ngưỡng cấu hình được trong config (không hardcode).
- Thưởng: Point, vé gacha, item, title hiển thị trong profile, cosmetic. Mỗi mốc nhận 1 lần.
- GUI trong `/me`: tổng thành tựu, đã đạt, chưa đạt, tiến độ, mốc tiếp theo, thưởng, đã nhận/chưa nhận.
- Đạt mốc → thông báo + âm thanh + nhận thưởng bằng GUI. Không tự trao lặp.

### 6.13 Admin Dashboard — `/rq admin gui`
Quyền: chỉ allowlist (so theo tên, không phân biệt hoa/thường) + console; OP không có trong allowlist bị từ chối;
kiểm tra quyền cả lúc mở GUI và từng thao tác; không tin dữ liệu client.
Trang: Tổng quan (số player đã ghi nhận, online, tổng Point, số quest daily/weekly active,
tổng quest hoàn thành, mùa TOP hiện tại, số rank, trạng thái DB, trạng thái config) —
Point (tìm, xem số dư, give/take/set, history, nguồn tạo Point) — Quest (xem 36 daily, weekly,
template, CRUD template, tiến độ player, reset theo tên có xác nhận, preview, history) —
Rank (server/custom, tạo, sửa tên+giá, bật/tắt, cấp/thu hồi, history mua, kho theo tên) —
TOP & Season (xem bảng, tạo/sửa/kết thúc mùa, history, tra thưởng, trạng thái trao thưởng) —
Player (tìm theo tên, profile, Point, rank dùng, kho rank, quest daily+weekly, achievement,
history giao dịch, thống kê TOP).
Reload config **không** được làm mất tiến độ quest hay quyền sở hữu rank.

## 7. GUI STANDARD (áp dụng cho mọi GUI)

GUI cần có: Profile, Quest, Active Quest, Rank Shop, Rank Storage, Rank Details, Purchase Confirmation,
Rank Creation, TOP, Gacha, Magic Shop, Ticket, Help, Achievement, Admin Dashboard.

- Có nút quay lại + nút đóng, phân trang khi danh sách dài.
- Kiểm tra quyền sở hữu và quyền admin ở mỗi click.
- Chống lấy item khỏi GUI, chống shift-click exploit, chống double-click / packet lặp.
- Hỗ trợ nhiều người chơi đồng thời, không dữ liệu GUI dùng chung.
- Không xử lý nặng trên server thread: mở GUI nhanh, dữ liệu nặng load async qua cache.
- Thao tác nhạy cảm (give/take/set Point, reset quest, kết thúc mùa, thu hồi rank) phải qua
  màn hình xác nhận + ghi `admin_audit_logs` (ai, mục tiêu, hành động, thời gian, kết quả).

## 8. LOCALIZATION

Việt hóa toàn bộ: tên GUI, mô tả, thông báo, lỗi, quest, rank, TOP, gacha, cosmetic, kill message,
feedback admin, README, tài liệu config. Text tùy chỉnh được trong config file lang.
Không để sót thông báo tiếng Anh do mod tự sinh.

## 9. RESOURCE PACK (server-side, không cần mod client)

Output: `RankQuest_ResourcePack.zip` — pack riêng, độc lập. Không nhồi toàn bộ asset vào JAR.

Cấu trúc 1.21.11 chuẩn: `pack.mcmeta` đúng phiên bản, namespace riêng, models, textures,
item definitions (nếu cần), particle textures. Không dùng cấu trúc pack đã lỗi thời.

Pipeline: `input → validate → model processing → texture optimize → generate → validate → zip → SHA-1 → output`.
Thêm cosmetic mới không phải sửa lại mod.

Mỗi cosmetic có metadata: id, tên, mô tả, model, texture, loại item, điều kiện sở hữu, kill message, hiệu ứng.

Asset: tự tạo, người dùng cung cấp, hoặc bên ngoài **có giấy phép phân phối phù hợp**.
Cấm asset thương mại/không có quyền; cấm tải và chạy script lạ.

Tối ưu: bỏ file không dùng, optimize PNG, texture không quá lớn, tái sử dụng texture,
poly thấp, hạn chế animation texture, hạn chế particle, nén ZIP hợp lý, không giảm chất lượng quá mức.
Báo cáo: tổng dung lượng, số model, số texture, texture lớn nhất, file trùng, lỗi asset.

### Phân phối pack — **admin tự lo, mod không code phần này**

Quyết định (chủ máy chốt): RankQuest **chỉ xuất artifact**, người vận hành tự đưa pack tới player.

Mod phải làm:
- Xuất file thật ra `config/rankquest/resourcepack/RankQuest_ResourcePack.zip` (+ `sha1.txt`,
  `version.json` gồm `packVersion`, `builtAt`, `sha1`, `size`, `cosmeticIds[]`).
- Lệnh `/rq resourcepack build` in ra: đường dẫn tuyệt đối, SHA-1, dung lượng, số file.
- README ghi rõ cách admin tự phân phối: `server.properties` (`resource-pack=<url>`,
  `resource-pack-sha1=<sha1>`, `require-resource-pack=false`), hoặc mod/CDN riêng của admin.
- Pack version tăng mỗi lần build khi có thay đổi asset (`pack_format` đúng 1.21.11).

Mod **tuyệt đối không**: tự push pack về client, tự đặt `resource-pack=` trong `server.properties`,
ghi đè config mod phân phối pack khác, tạo hệ thống download nội bộ, hay giả định mod khác hỗ trợ nhiều pack.
→ Không có class `ResourcePackIntegration`. Không có network code cho pack.

Compatibility: pack phải dùng namespace riêng (vd `rankquest`) và không đè model/texture ID của pack
khác; nếu phát hiện trùng tên file với pack hiện có thì báo cáo, không tự ghi đè.

> Lưu ý kỹ thuật: item/texture cosmetic chỉ hiện nếu **cả** Data Components (server-side) và pack
> (client-side) khớp. Nếu player chưa nhận pack, item vẫn phải dùng được và hiển thị vanilla bình thường,
> không gây lỗi item / mất item.

## 10. PERFORMANCE

Event-driven; không quét toàn bộ player mỗi tick; không query DB trên server thread (async executor có
giới hạn, queue + batch write); cache dữ liệu nóng; GUI inventory nhẹ; hạn chế particle/animation;
không leak memory; shutdown an toàn (flush queue, đóng DB); không block tick; có logging + profiling cơ bản.

## 11. ARCHITECTURE

Tách lớp, không viết tất cả trong một class:
`RankQuestMod, ConfigManager, DatabaseManager, PlayerDataManager, EconomyManager, QuestManager,
QuestGenerator, QuestProgressTracker, WeeklyQuestManager, AchievementManager, RankManager,
CustomRankManager, LeaderboardManager, SeasonManager, RewardManager, GachaManager, TicketManager,
CosmeticManager, WeaponCosmeticManager, KillMessageManager, MagicShopManager, ResourcePackGenerator,
ResourcePackValidator, ResourcePackManifest, ProfileManager, GuiManager, CommandManager,
PermissionManager, BotManager, SoundManager, EventHandler, AuditLogger, AsyncExecutor`.

## 12. PHASES (mỗi phase phải build + test xanh)

| Phase | Nội dung | Cổng ra |
|---|---|---|
| P0 | Gate 0 verify + Gradle project (Loom 1.19.7 / Gradle 9.8.2 / Fabric API 0.141.7) + mod init + ConfigManager + PermissionManager + SQLite core + migration v1 + `/huongdan` | `./gradlew clean build` xanh, server start sạch |
| P1 | EconomyManager + transaction + `/point` `/balance` + profile khung | test chống âm/số dư/trùng |
| P2 | Daily quest + anti-repeat generator + progress tracker + `/quest`, `/quest active` | đúng 36/ngày, đúng 3 mỗi ô, cooldown lặp |
| P3 | Rank server + custom rank + ticket + entitlement + kho rank | luồng mua đủ 8 bước, không trùng, không mất rank cũ |
| P4 | TOP daily + season + `/top*` | reset + thưởng chống trùng, đúng mùa |
| P5 | Gacha `/gacha` | kết quả chốt trước animation, 30s, không nhận lặp |
| P6 | Weapon cosmetics + kill message + `/magicshop` | combat/enchant/Data Components nguyên vẹn |
| P7 | Achievement (định nghĩa + tiến độ + GUI + thưởng) | không thưởng lặp |
| P8 | Weekly quest | reset thứ Hai, giữ tiến độ sau restart |
| P9 | Resource pack pipeline + generator (xuất ZIP + SHA-1 + version.json) | ZIP build thật, validate, `/rq resourcepack build` in path + sha1 |
| P10 | Admin Dashboard + audit log | từ chối non-admin và OP ngoài allowlist |
| P11 | Perf pass + shutdown an toàn + full test matrix + gói bàn giao | toàn bộ mục 13 xanh |

Báo cáo cuối mỗi phase (ngắn):
```
PHASE <id>: PASS|FAIL
Đã làm:
File chính:
Build: <lệnh> -> <kết quả thật>
Test đã chạy: <tên> -> <kết quả>
Chưa kiểm chứng / giới hạn:
Bước tiếp theo:
```

## 13. TEST MATRIX (chạy thật, ghi kết quả từng mục)

Ghi kết quả từng số: PASS / FAIL / chưa kiểm chứng.

**Quyền** — 1 player thường dùng mọi lệnh player · 2 allowlist dùng lệnh quản trị ·
3 người ngoài allowlist bị từ chối (lệnh + GUI) · 4 OP ngoài allowlist vẫn bị từ chối ·
4b tên trong allowlist khớp không phân biệt hoa/thường ·
4c `/rq admin rename` đổi khóa toàn bộ bảng, có transaction + audit log.

**Kinh tế & DB** — 5 give/take/set đúng, không âm, có log · 6 đồng thời không sai số dư/trùng ·
7 crash giữa transaction không hỏng DB · 8 migration + backup + recovery.

**Quest** — 9 đúng 36/ngày và 3 mỗi ô · 10 giới hạn 3 daily active + slot ·
11 anti-repeat đúng cooldown, không 3 quest chỉ khác số lượng · 12 quest không khả thi bị loại, có log ·
13 trễ hạn bị trừ Point, người chưa nhận không bị phạt · 14 weekly reset đúng thứ Hai 00:00 VN ·
15 tiến độ weekly còn sau restart · 16 reload template không mất tiến độ.

**Rank & cosmetic** — 17 luồng mua đủ 8 bước · 17b vé: mua bằng Point trừ đúng, không âm, không chuyển nhượng ·
18 không mua trùng, đổi rank không mất rank cũ ·
19 custom rank không cấp được quyền OP/admin · 20 không tự nhận cosmetic bằng tên rank ·
21 rank giữ nguyên sau reload config.

**TOP & Season** — 22 daily reset + thưởng 100/50/25 mỗi bảng, không trùng · 23 bot bị loại khỏi TOP ·
24 season có history, không thưởng trùng · 25 mùa mới không ghi đè mùa cũ.

**Gacha & combat** — 26 kết quả chốt trước animation, nút dừng vô hiệu, tự dừng 30s ·
27 không nhận thưởng lặp · 28 damage/attack speed/durability nguyên vẹn ·
29 enchantment + tên + Data Components nguyên vẹn, vẫn enchant được ·
30 kill message đúng cho player/mob/projectile kill và trường hợp không có killer ·
31 tắt được → vanilla.

**Achievement** — 32 đạt mốc → thông báo + nhận qua GUI · 33 không thưởng 2 lần, tính từ event hợp lệ.

**Admin Dashboard** — 34 non-admin bị từ chối · 35 không giả mạo được thao tác GUI ·
36 thao tác nhạy cảm có xác nhận + audit log.

**Resource pack** — 37 ZIP hợp lệ, `pack.mcmeta` đúng 1.21.11, SHA-1 + `version.json` đúng ·
38 validate đủ model/texture/item definition · 39 báo cáo tối ưu đầy đủ ·
40 namespace riêng, không đè model/texture ID pack khác ·
41 không có network code / không sửa `server.properties`, player không có pack vẫn dùng item bình thường.

**Vận hành** — 42 nhiều player đồng thời không lỗi · 43 restart không mất dữ liệu ·
44 không block tick, không DB trên server thread · 45 shutdown an toàn, không leak.

## 14. BÀN GIAO

Full source + Gradle project; `RankQuest.jar` build thật; Resource Pack ZIP + SHA-1;
schema DB + migration; config mẫu + lang vi; README tiếng Việt; hướng dẫn cài đặt, cấu hình,
Admin Dashboard, weekly quest, thêm achievement, tạo mùa TOP, cách tự phân phối pack
(`server.properties` / CDN / mod riêng của admin);
báo cáo tối ưu pack; báo cáo test thật; danh sách API đã xác minh.

Lệnh build: `./gradlew clean build`.

## 15. QUYẾT ĐỊNH ĐÃ CHỐT (không hỏi lại)

| # | Quyết định |
|---|---|
| D1 | **Project mới tinh**, không phải update code cũ. Không cần tương thích DB/format cũ. |
| D2 | **Spec = V3**: 36 quest/ngày = 4 loại (KILL/MINE/FISHING/FARMING) × 3 độ khó × 3. |
| D3 | **Offline-mode**, định danh người chơi = **tên** (mục 3). Không dùng UUID làm khóa. |
| D4 | **Resource pack**: chỉ xuất `RankQuest_ResourcePack.zip` + `sha1.txt` + `version.json`.
Không code tích hợp, không push pack, không sửa `server.properties` (mục 9). |
| D5 | Version env đã verify (mục 2) — không đổi, không nâng Minecraft lên 26.x. |

Chỉ hỏi lại khi: (a) cần thêm dependency ngoài `sqlite-jdbc` + Fabric API; (b) một yêu cầu tự mâu thuẫn;
(c) quyền truy cập file/thư mục bị từ chối.

## 16. PHONG CÁCH TRẢ LỜI

Ngắn, kỹ thuật, không lan man. Mỗi lượt nêu rõ: đang ở phase nào, đã chạy gì, kết quả thật,
phần chưa kiểm chứng. Không hứa "sẽ làm" thay cho hành động.
