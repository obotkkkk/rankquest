# RankQuest — CORE và cách phát triển module mới

Tài liệu này mô tả **module `rankquest-core`** (những gì nó cung cấp) và **quy trình thêm một module mới**
(gacha, achievement, magicshop, season, ...). Đọc kèm `SPEC.md` (luật bất biến) và `TEST.md` (cách test).

---

## 1. Kiến trúc

```
rankquest-core      (bắt buộc)  config • quyền • SQLite • kinh tế Point • API • registry lệnh
   ├── rankquest-quest     nhiệm vụ ngày (GUI /quest)
   ├── rankquest-rank      rank + vé tạo rank + prefix chat + nametag + ability
   ├── rankquest-top       bảng xếp hạng + trao thưởng + rank top
   └── rankquest-cosmetic  skin (resource pack)
```

- **Mỗi module = 1 jar riêng.** Server chỉ cần `core` là chạy; module nào cài thì có phần đó.
- Module **không bao giờ** tự mở SQLite / tự đọc `config.json` — chỉ đi qua `RankQuestAPI`.
- Thứ tự nạp không quan trọng: module dùng **lazy init** (tạo manager ở lần dùng đầu tiên
  hoặc trong `SERVER_STARTED`, không phải trong constructor).

---

## 2. Core cung cấp gì

| Thành phần | Class | Việc dùng |
|---|---|---|
| Điểm truy cập | `api.RankQuestAPI` | lấy config/permissions/database/economy/server, đăng ký hook |
| Quyền lợi rank | `api.Perks` (record) | `questSlots`, `cancelPerDay`, `rewardBonusPct` |
| Cấu hình | `config.ConfigManager` | `config/rankquest/config.json` (admin, bot) |
| Phân quyền | `permission.PermissionManager` | `isAdmin`, `isBot`, `canParticipate` |
| CSDL | `db.DatabaseManager` | 1 connection + 1 thread DB, `async` / `sync` / `connection` / `audit` |
| Tiền tệ | `economy.EconomyManager` | cộng/trừ/set/chuyển Point, chống âm, chống cộng trùng |
| Lệnh | `command.CommandRegistry` | gộp lệnh nhiều module vào 1 dispatcher |
| Tiện ích | `util.NameKey` `util.Message` `util.Suggest` | chuẩn hoá tên, gửi tin, tab-complete tên người chơi |

### 2.1 `RankQuestAPI` — mặt tiền duy nhất

```java
RankQuestAPI.config()        // ConfigManager
RankQuestAPI.permissions()   // PermissionManager
RankQuestAPI.database()      // DatabaseManager
RankQuestAPI.economy()       // EconomyManager
RankQuestAPI.server()        // MinecraftServer (null trước SERVER_STARTED)
RankQuestAPI.isReady()

RankQuestAPI.perks(name)     // Perks của rank đang dùng (module rank đăng ký provider)
RankQuestAPI.abilities(name) // List<String> ability (vd. "sneak_invisibility")
RankQuestAPI.rankLine(name)  // "✦ Bạch Kim #III ✦ (r041)" hoặc null
```

Đăng ký hook (module rank làm, module khác chỉ đọc):

```java
RankQuestAPI.setPerkProvider(name -> manager().perksFor(name));
RankQuestAPI.setAbilityProvider(name -> manager().abilitiesFor(name));
RankQuestAPI.setRankLineProvider(name -> /* dòng mô tả rank cho /me */);
RankQuestAPI.setTopRankHook(new RankQuestAPI.TopRankHook() {
    public String grant(String player, String rankId, String display, String prefix, Perks perks) { ... }
    public String revoke(String player, String rankId) { ... }
});
```

### 2.2 `DatabaseManager` — luật quan trọng

```java
db.sync(() -> { ...trả về T... });     // chạy trên thread DB, CHẶN thread gọi (tối đa 15s)
db.async("ten.task", () -> { ... });   // xếp hàng trên thread DB, không chặn
db.connection();                        // Connection dùng chung, chỉ dùng BÊN TRONG sync/async
db.audit(actor, action, target, detail, "OK");
db.onDbThread();                        // đang ở thread DB? (sync lồng nhau tự chạy trực tiếp)
```

- **Luật I9:** server thread KHÔNG được query DB trực tiếp. Trong lệnh/GUI hãy dùng `async` + callback,
  hoặc `sync` cho thao tác rất nhỏ (mở GUI, 1 dòng SELECT) — nhưng tuyệt đối không query trong tick.
- Không mở connection thứ hai. Không gọi `async` lồng `sync` từ server thread khi đã ở thread DB (đã xử lý).
- Schema: `PRAGMA user_version`. Danh sách migration nằm ở `DatabaseManager.MIGRATIONS` (hiện **v8**).

### 2.3 `EconomyManager` — mọi thay đổi Point phải đi qua đây

```java
int bal = eco.balanceSync(name);                                     // đọc (thread DB)
eco.balanceAsync(name, bal -> { ... });                              // callback ở server thread
EconomyManager.Result r = eco.addSync(name, 500, "quest.reward",
        "quest:" + day + ":" + questId + ":" + name, "system");      // idempotency key
eco.addSync(name, -100, "rank.buy", "buy:" + rankId, name);          // trừ
eco.subtractUpToDirect(name, 100, ...);                              // trừ tối đa, không âm
eco.setSync(name, 0, "admin.set", null, actor);
eco.transferSync(from, to, 500, "pay", actor);
List<String> h = eco.historySync(name, 10);
```

- **Không bao giờ** UPDATE `points_balance` bằng tay — sẽ mất lịch sử/không chống âm.
- `idempotencyKey`: cùng key chỉ áp dụng **1 lần** (chống double-click, chống trao thưởng lại sau restart).
  Dùng dạng `"<loai>:<ngay>:<id>:<player>"`.

### 2.4 `CommandRegistry` — gộp lệnh

```java
CommandRegistry.addPlayer(Commands.literal("gacha").executes(ctx -> openGui(ctx.getSource())));
CommandRegistry.addRqGroup("gacha", g -> g
        .then(Commands.literal("reload").executes(ctx -> reload(ctx.getSource()))));
// -> /gacha ; /rq gacha reload   (tự gộp với /rq admin, /rq quest, /rq top của module khác)
```

### 2.5 Quyền: OP **không** phải admin RankQuest

```java
boolean console = source.getEntity() == null;
if (!RankQuestAPI.permissions().isAdminOrConsole(source.getTextName(), console)) {
    return Message.noPermission(source);   // gửi "§cBạn không có quyền quản trị RankQuest."
}
```

Admin = tên trong `config/rankquest/config.json → admin.ten_admin` + console.
Bot = `bot.ds_bot` → không được nhận thưởng, không lên TOP, perks = NONE.

### 2.6 Tên người chơi = khoá (offline-mode)

```java
String key = NameKey.of(raw);     // trim + lowercase(Locale.ROOT)  -> luôn dùng key này
NameKey.same(a, b);               // so sánh không phân biệt hoa/thường
```
Mọi bảng dùng `COLLATE NOCASE` và ghi bằng `NameKey.of(...)`. Không dùng UUID làm khoá.

---

## 3. Vòng đời khởi tạo

```
Fabric load
 └─ RankQuestMod.onInitialize()            (core)
     config.load() → database.init() → migrate() → RankQuestAPI.init(...)
     CommandRegistrationCallback → CoreCommands + CommandRegistry.install()
     SERVER_STARTED → RankQuestAPI.setServer(server)

 └─ TopModule / RankQuestQuest / RankQuestRank .onInitialize()   (thứ tự bất kỳ)
     CommandRegistry.addPlayer / addRqGroup          (chỉ đăng ký, chưa đụng DB)
     SERVER_STARTED → tạo manager, refresh config, đăng ký provider

 SERVER_STOPPING → database.close()  (flush hàng đợi)
```

⇒ **Trong `onInitialize()` chỉ được đăng ký listener/lệnh.** Tạo manager, đọc DB, đọc config đặt trong
`SERVER_STARTED` hoặc lazy (`if (manager == null) init()`).

---

## 4. Thêm module mới — 9 bước

Ví dụ thêm module **`gacha`** (vòng quay bằng vé).

### Bước 1 — Khai báo trong `settings.gradle`

```gradle
include 'gacha'
project(':gacha').name = 'rankquest-gacha'
```

### Bước 2 — `gacha/build.gradle`

```gradle
base { archivesName = 'rankquest-gacha' }
```

Chỉ cần thế: block `subprojects { }` ở `build.gradle` gốc đã tự thêm minecraft, mappings,
fabric-api, `implementation project(':rankquest-core')` và JUnit.

### Bước 3 — `gacha/src/main/resources/fabric.mod.json`

```json
{
  "schemaVersion": 1,
  "id": "rankquest-gacha",
  "version": "${version}",
  "name": "RankQuest Gacha",
  "environment": "server",
  "entrypoints": { "main": ["com.rankquest.gacha.GachaModule"] },
  "depends": {
    "fabricloader": ">=0.20.1",
    "minecraft": "~1.21.11",
    "java": ">=21",
    "fabric-api": "*",
    "rankquest-core": ">=1.0.0"
  }
}
```

⚠️ `"rankquest-core": ">=1.0.0"` là bắt buộc — thiếu là Fabric nạp module khi chưa có core → crash.
Nếu module cần mixin: thêm `"mixins": ["rankquest-gacha.mixins.json"]`.

### Bước 4 — Entrypoint `GachaModule.java`

```java
package com.rankquest.gacha;

import com.rankquest.command.CommandRegistry;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.commands.Commands;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class GachaModule implements ModInitializer {

    public static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");
    private static GachaManager manager;

    public static GachaManager manager() {
        if (manager == null) {
            manager = new GachaManager(com.rankquest.api.RankQuestAPI.database(),
                    com.rankquest.api.RankQuestAPI.economy());
        }
        return manager;
    }

    @Override
    public void onInitialize() {
        CommandRegistry.addPlayer(Commands.literal("gacha").executes(ctx -> GachaGui.open(ctx.getSource())));
        CommandRegistry.addRqGroup("gacha", g -> g
                .then(Commands.literal("reload").executes(ctx -> reload(ctx.getSource()))));

        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            GachaConfig.reload();
            LOGGER.info("[RankQuest] module gacha da nap ({} vat pham)", GachaConfig.get().items.size());
        });
    }
}
```

### Bước 5 — Bảng dữ liệu riêng

Hai cách, chọn **một**:

**(a) Thêm migration vào core** (khuyến nghị — có version, tự chạy 1 lần):
mở `core/src/main/java/com/rankquest/db/DatabaseManager.java`, thêm **một phần tử** vào cuối `MIGRATIONS`:

```java
// v9: lich su quay gacha
new String[]{
        """
        CREATE TABLE IF NOT EXISTS gacha_rolls (
            id          INTEGER PRIMARY KEY AUTOINCREMENT,
            player_name TEXT NOT NULL COLLATE NOCASE,
            item_id     TEXT NOT NULL,
            created_at  INTEGER NOT NULL
        )
        """,
        "CREATE INDEX IF NOT EXISTS idx_gacha_player ON gacha_rolls(player_name, id DESC)"
}
```

Chỉ được **append** — không sửa/xoá migration cũ (server đã chạy rồi sẽ lệch schema).

**(b) Tự tạo bảng trong module** (không muốn đụng core):

```java
db.async("gacha.init", () -> {
    try (var st = db.connection().createStatement()) {
        st.execute("CREATE TABLE IF NOT EXISTS gacha_rolls (...)");
    } catch (SQLException e) { LOGGER.error("...", e); }
});
```
Nhược: không có version, phải tự `IF NOT EXISTS` mọi thứ.

### Bước 6 — Config riêng, có hot-reload

Pattern chuẩn (giống `TopConfig`): copy file mặc định trong jar ra `config/rankquest/gacha/gacha.json`
ở lần đầu, đọc bằng Gson, cho admin `/rq gacha reload`.

```java
public final class GachaConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String RESOURCE = "/rankquest/gacha.json";
    private static TopConfig-like current;

    public static synchronized void reload() { current = load(); }
    public static synchronized GachaConfig get() { if (current == null) current = load(); return current; }

    private static GachaConfig load() {
        Path dir = FabricLoader.getInstance().getConfigDir().resolve("rankquest/gacha");
        Path file = dir.resolve("gacha.json");
        try {
            Files.createDirectories(dir);
            if (Files.notExists(file)) {
                try (InputStream in = GachaConfig.class.getResourceAsStream(RESOURCE)) {
                    if (in != null) Files.write(file, in.readAllBytes());
                }
            }
            if (Files.exists(file)) {
                var parsed = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), GachaConfig.class);
                if (parsed != null) return parsed;
            }
        } catch (Exception e) { /* log + dùng default */ }
        return new GachaConfig();
    }
}
```

Đặt file mặc định ở `gacha/src/main/resources/rankquest/gacha.json`.

### Bước 7 — Kinh tế / thưởng: luôn có idempotency key

```java
var r = RankQuestAPI.economy().subtractUpToDirect(name, 500, "gacha.roll",
        "gacha:" + name + ":" + System.currentTimeMillis(), "system");
if (!r.ok()) { player.sendSystemMessage(Component.literal("§cBạn không đủ Point.")); return; }
```

`Result.ok()` / `Result.fail(balance, error)` — luôn kiểm tra, đừng bỏ qua.

### Bước 8 — GUI (không dùng chat text)

```java
SimpleContainer inv = new SimpleContainer(54);
inv.setItem(13, item(Items.ENDER_CHEST, "§d§lVÒNG QUAY", "§7Click để quay (500 Point)"));

player.openMenu(new SimpleMenuProvider((syncId, playerInv, p) ->
        new ChestMenu(MenuType.GENERIC_9x6, syncId, playerInv, inv, 6) {
            @Override
            public void clicked(int slotId, int button, ClickType type,
                                net.minecraft.world.entity.player.Player pl) {
                // KHÔNG gọi super -> không lấy được item ra ngoài
                if (slotId == 13 && pl instanceof ServerPlayer sp) { roll(sp); }
            }
            @Override public ItemStack quickMoveStack(net.minecraft.world.entity.player.Player pl, int i) {
                return ItemStack.EMPTY;   // chặn shift-click
            }
        }, Component.literal("§d§l✦ VÒNG QUAY ✦")));
```

Quy ước GUI trong dự án:
- Luôn `MenuType.GENERIC_9xN` đúng số hàng (`typeFor(size)`), **không hardcode 9x6** khi container nhỏ hơn.
- Không bao giờ gọi `super.clicked(...)` → người chơi không lấy được item.
- Ghi đè `quickMoveStack` trả `ItemStack.EMPTY`.
- Mở lại GUI sau hành động async phải bọc `server.execute(() -> ...)`.

### Bước 9 — Test + build

Test JUnit thuần (không cần Minecraft) đặt ở `gacha/src/test/java/...`:

```java
class GachaTest {
    @Test void quayTruPointVaCoKetQua(@TempDir Path dir) throws Exception {
        var db = new com.rankquest.db.DatabaseManager(dir.resolve("rankquest"));
        db.init();
        var eco = new com.rankquest.economy.EconomyManager(db);
        eco.addSync("Jok", 1000, "test", null, "test");
        var m = new GachaManager(db, eco);
        String item = m.rollSync("Jok");
        assertNotNull(item);
        assertEquals(500, eco.balanceSync("Jok"));
        db.close();
    }
}
```

Build + test:

```bash
export JAVA_HOME=~/buildtools/jdk-25.0.5.1+2   # Loom 1.19.7 cần JVM >= 25
./gradlew build --no-daemon --console=plain    # hoặc: gradle build
```

Kết quả: `gacha/build/libs/rankquest-gacha-1.0.0.jar`.

---

## 5. Checklist trước khi báo "xong"

- [ ] `./gradlew build` **BUILD SUCCESSFUL**, test `failures=0 errors=0`.
- [ ] Server thread không query DB (mọi thứ qua `sync`/`async`).
- [ ] Mọi thay đổi Point đi qua `EconomyManager` và **có idempotency key**.
- [ ] Không trao thưởng 2 lần (quest/TOP/gacha/season).
- [ ] Bot bị loại khỏi mọi phần thưởng & bảng xếp hạng.
- [ ] Lệnh admin kiểm tra `isAdminOrConsole` (OP không tự động là admin).
- [ ] Text hiển thị 100% tiếng Việt, tên lệnh ASCII không dấu.
- [ ] GUI: không lấy được item ra, `Esc` đóng được, không crash khi container nhỏ hơn 54.
- [ ] Config đọc từ `config/rankquest/<module>/` và có lệnh reload.
- [ ] Migration chỉ **append**, không sửa cái cũ.
- [ ] Copy jar vào `dist/mods/` + `mods/` server, hoặc push để GitHub Actions build.

---

## 6. Mẫu nhanh: module nhỏ nhất có thể

```
achievement/
├── build.gradle                       -> base { archivesName = 'rankquest-achievement' }
└── src/main/
    ├── java/com/rankquest/achievement/
    │   ├── AchievementModule.java     -> implements ModInitializer
    │   └── AchievementManager.java    -> dùng RankQuestAPI.database() + economy()
    └── resources/
        └── fabric.mod.json            -> depends rankquest-core
```

`AchievementModule`:

```java
public final class AchievementModule implements ModInitializer {
    @Override
    public void onInitialize() {
        CommandRegistry.addPlayer(
                Commands.literal("thanhtuu").executes(ctx -> AchievementGui.open(ctx.getSource())));
        ServerLifecycleEvents.SERVER_STARTED.register(s ->
                LOGGER.info("[RankQuest] module achievement da nap"));
    }
}
```

Thêm vào `settings.gradle` + `rankquest: DEPENDS` trong `fabric.mod.json` là xong.
