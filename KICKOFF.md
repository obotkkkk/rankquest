# RANKQUEST — KICKOFF (đọc file này trước, rồi mở SPEC.md)

Bạn là agent triển khai mod Minecraft Fabric **RankQuest** (server-side, offline-mode).
Toàn bộ đặc tả nằm trong `SPEC.md` cùng thư mục. File này chỉ là điểm bắt đầu + phần đã chốt.

## 0. Đọc theo thứ tự

1. `SPEC.md` mục 0–2 (vai trò, 13 luật bất biến, environment đã verify).
2. `SPEC.md` mục 15 (5 quyết định đã chốt — **không hỏi lại**).
3. `CORE.md` — core cung cấp API gì + **cách thêm module mới** (gacha, achievement, season...).
4. Làm theo phase ở mục 12. Không nhảy phase. Mỗi phase: build + test + báo PASS/FAIL.

## 1. Đã chốt (không hỏi lại)

| # | Nội dung |
|---|---|
| D1 | Project mới tinh, không có code cũ cần giữ. |
| D2 | 36 quest/ngày = 4 loại (KILL/MINE/FISHING/FARMING) × 3 độ khó × 3. |
| D3 | Offline-mode → **định danh = tên người chơi** (COLLATE NOCASE), không dùng UUID làm khóa. |
| D4 | Resource pack: **chỉ xuất** `RankQuest_ResourcePack.zip` + `sha1.txt` + `version.json`. Không code tích hợp, không push pack, không sửa `server.properties`. |
| D5 | Không đổi version env; không nâng Minecraft lên 26.x. |

## 2. Environment (đã verify 2026-12-06)

```
minecraft_version = 1.21.11      (javaVersion 21, release 2025-12-09)
loader_version    = 0.20.1
fabric_api_version= 0.141.7+1.21.11
loom_version      = 1.19.7       (plugin id: net.fabricmc.fabric-loom-remap)
gradle (wrapper)  = 9.8.2
mappings          = loom.officialMojangMappings()
java              = 21
```

`scaffold/` đã có sẵn file khởi tạo đúng bộ version trên.

**Đã verify thật (06/12/2026, GitHub Codespace `redesigned carnival` / `obotkkkk/RDG`):**
- `gradle build` → **BUILD SUCCESSFUL** (2m39s), jar 12.1MB có `sqlite-jdbc-3.54.1.0` nested.
- `gradle runServer` → server boot sạch: `[RankQuest] booting (P0 scaffold)` → `Done (0.957s)`.
- Codespace có sẵn JDK 25 + Gradle 9.8.2 — dùng codespace để build/test, máy local chỉ code.
- Chưa build được trên máy local Debian: chỉ có JDK 21, Loom 1.19.7 đòi JVM ≥ 25.

## 3. Bootstrap build (project da co san khung 9 module)

Build trên codespace (khuyến nghị, máy local yếu/thiếu JDK 25):
```bash
gh codespace ssh -c redesigned-carnival-pj56p64x9gqvc6g49 -- \
  'cd /workspaces/RDG/rankquest && gradle build --no-daemon --console=plain'
```

Test server (dev server) trên codespace:
```bash
gh codespace ssh -c redesigned-carnival-pj56p64x9gqvc6g49 -- \
  'cd /workspaces/RDG/rankquest && gradle runServer --no-daemon --console=plain'
# log phải có: Done (...)! For help, type "help"  +  [RankQuest] booting
```
Xem trước đó: `run/eula.txt` = `eula=true`, `run/server.properties` = `online-mode=false`.
Để test lệnh không cần client: bật `enable-rcon=true` + `rcon.password=...` trong `run/server.properties`
rồi gửi lệnh qua rcon (hoặc gõ trực tiếp nếu attach được stdin của `runServer`).

## 4. Cấu trúc project (9 mod riêng)

Mỗi phần là **1 mod / 1 jar riêng** để dễ sửa và dễ bật tắt:

| Module (thư mục) | Mod id | Nội dung | Phase |
|---|---|---|---|
| `core` | `rankquest-core` | config, permission, SQLite, economy, API dùng chung | P0–P1 |
| `quest` | `rankquest-quest` | 36 nhiệm vụ ngày + nhiệm vụ tuần + chống trùng | P2, P8 |
| `rank` | `rankquest-rank` | rank server, rank tự tạo, kho rank, vé | P3 |
| `top` | `rankquest-top` | TOP 4 bảng + mùa giải | P4 |
| `gacha` | `rankquest-gacha` | vòng quay bằng vé | P5 |
| `cosmetic` | `rankquest-cosmetic` | skin kiếm/giáp, kill message, magicshop | P6 |
| `achievement` | `rankquest-achievement` | thành tựu Bronze..Diamond | P7 |
| `admin` | `rankquest-admin` | Admin Dashboard + audit | P10 |
| `rsp` | `rankquest-rsp` | sinh `RankQuest_ResourcePack.zip` | P9 |

Quy tắc:
- `core` **bắt buộc** trên server; module khác khai báo `depends: rankquest-core` trong `fabric.mod.json`.
- Module phụ **không** truy cập trực tiếp ConfigManager/DatabaseManager — chỉ qua `RankQuestAPI` (core).
- Lệnh gom qua `CommandRegistry`: `addPlayer(...)` cho lệnh player, `addRqGroup("admin", b -> b.then(...))`
  cho nhóm `/rq`, nên nhiều mod góp chung một root mà không đăng ký trùng.
- Một mod lỗi/không cài thì các mod còn lại vẫn chạy.

## 5. Thứ tự phase (chi tiết ở SPEC.md mục 12)

```
P0  gradle + mod init + ConfigManager + PermissionManager + SQLite + migration v1 + /huongdan
P1  Point economy + transaction + /point /balance
P2  Daily quest + anti-repeat generator + /quest
P3  Rank server + custom rank + ticket + entitlement
P4  TOP daily + season
P5  Gacha
P6  Weapon cosmetic + kill message + /magicshop
P7  Achievement
P8  Weekly quest
P9  Resource pack generator (ZIP + sha1 + version.json)
P10 Admin Dashboard + audit log
P11 Perf pass + shutdown + full test matrix + gói bàn giao
```

## 6. Luật không được vi phạm (tóm tắt — bản đầy đủ ở SPEC.md mục 1)

- Server-side only, không cần mod client.
- OP ≠ admin RankQuest. Chỉ allowlist theo tên trong config + console.
- Một currency duy nhất: Point. Không âm, không trùng, có transaction log.
- Cosmetic không đổi damage/attack speed/durability/enchant/tên/Data Components.
- Không mất dữ liệu khi crash/restart.
- Không block server tick, không query DB trên server thread.
- 100% text tiếng Việt; tên lệnh ASCII không dấu.
- Không báo build/test thành công khi chưa chạy lệnh thật.

## 7. Báo cáo mỗi phase (đúng format này)

```
PHASE <id>: PASS|FAIL
Đã làm:
File chính:
Build: <lệnh> -> <kết quả thật, số dòng output>
Test đã chạy: <tên test> -> PASS/FAIL
Chưa kiểm chứng / giới hạn:
Bước tiếp theo:
```

## 8. Dừng và hỏi khi

- Cần dependency ngoài `fabric-api` + `sqlite-jdbc` (xorg).
- Spec tự mâu thuẫn.
- Build fail vì version/artifact không tồn tại.
- Cần quyền ghi ngoài thư mục project.
