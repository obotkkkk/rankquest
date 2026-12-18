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

---

## 7. Lớp service dùng chung (v1.9.0)

Từ 1.9.0, Core không chỉ là "API tiện ích" mà là **nền tảng dịch vụ** cho mọi module hiện tại và
tương lai (Tax, EconomyShop, Pet, Auction, Trading, Banking, Quest, Progression). Nguyên tắc:

1. **Không module nào tự trừ/cộng Point trực tiếp** — mọi giao dịch đi qua `TransactionService`.
2. **Không module nào tự tính thuế** — hỏi `TaxService`.
3. **Không module nào tự mở bảng DB riêng cho tiền/pet/module** — dùng `StorageService` của Core.
4. Mọi service **lấy từ `RankQuestAPI`**, không `new` trong module.

| Service | Accessor | Dùng để |
|---|---|---|
| `TransactionService` | `RankQuestAPI.transactions()` | chuyển Point atomic, idempotent, có thuế + lịch sử + rollback |
| `TaxService` | `RankQuestAPI.taxes()` | cấu hình/tính thuế runtime theo danh mục |
| `EconomyService` | `RankQuestAPI.economyService()` | số dư/tài khoản/nạp/rút theo `AccountRef` |
| `EventBus` | `RankQuestAPI.events()` | sự kiện Core, có pre-event huỷ được |
| `ModuleService` | `RankQuestAPI.modules()` | đăng ký module, dependency, service registry |
| `PlayerService` | `RankQuestAPI.players()` | online/offline name ↔ UUID |
| `PetService` | `RankQuestAPI.pets()` | pet: tạo, XP, level, ability |
| `StorageService` | `RankQuestAPI.storage()` | khoá đọc/ghi bền vững + account store |
| `SchedulerService` | `RankQuestAPI.scheduler()` | chạy trên server thread / DB thread / delay theo tick |

`RankQuestAPI.API_VERSION` = **3** (1, 2 vẫn được `requireApi` chấp nhận nên module cũ không vỡ).

### 7.1 Giao dịch: `TransactionService`

```java
TransactionResult result = RankQuestAPI.transactions().execute(
        TransactionRequest.builder()
                .from(AccountRef.playerWallet(name))     // null = hệ thống phát hành Point
                .to(AccountRef.serverTreasury())         // null = huỷ Point (burn)
                .amount(BigDecimal.valueOf(1344))        // giá gốc, CHƯA gồm thuế
                .quantity(1)
                .type(TransactionType.SHOP_BUY)
                .taxCategory(TaxCategory.SHOP_BUY)       // Core tự tính + tự thu
                .taxSide("payer")                        // ghi đè phía chịu thuế nếu cần
                .reason("shop.buy.eco")
                .idempotencyKey("shop.buy.eco:" + name + ":" + itemKey + ":" + UUID.randomUUID())
                .actor(name)
                .meta("item", itemId)
                .build());

if (!result.ok()) { /* result.error() là câu tiếng Việt, hiện thẳng cho người chơi */ }
BigDecimal daTra  = result.paidBySource();     // gồm thuế
BigDecimal daNhan = result.receivedByTarget();  // đã trừ thuế (nếu thuế phía người nhận)
BigDecimal thue   = result.taxAmount();
```

Bảo đảm của Core (đã có test):

- **Atomic**: trừ + cộng + thuế nằm trong **một** transaction SQLite; lỗi giữa đường thì rollback sạch.
- **Idempotent**: cùng `idempotencyKey` trả lại đúng kết quả cũ, `result.replay() == true`,
  không trừ tiền lần 2. Đây là lý do **mọi** module phải sinh key duy nhất cho mỗi lần mua.
- **Không double-tax**: thuế được tính **một lần** trong `TransactionService`, module không tự cộng thêm.
- **Kiểm tra số dư** trước khi ghi; thiếu tiền → `ok=false`, không có dòng nào trong lịch sử.
- **Lịch sử**: `core_transactions` (tra cứu qua `getTransaction`, `history`, `playerHistory`).
- **Sự kiện**: `BeforeTransactionEvent` (huỷ được), `TransactionCompletedEvent`,
  `TransactionFailedEvent`, `BalanceChangedEvent`, `TaxCollectedEvent`.
- **Async**: `executeAsync(request, callback)` chạy trên DB thread; callback về server thread.

### 7.2 Thuế: `TaxService`

Thuế có **danh mục** (`shop_buy`, `shop_sell`, `player_trade`, `auction`, `transfer`, `reward`,
hoặc danh mục tự đăng ký `taxes.registerCategory("bang hoi")`). Mỗi danh mục có:

| Trường | Ý nghĩa |
|---|---|
| `enabled` | bật/tắt thuế cho danh mục |
| `mode` | `PERCENTAGE` (%) hoặc `FIXED` (Point tuyệt đối) |
| `rate` / `fixed` | tham số theo mode |
| `minTax` / `maxTax` | sàn/trần (0 = không giới hạn) |
| `perItem` | nhân thuế theo số lượng |
| `side` | `PAYER` (người trả chịu), `RECEIVER` (người nhận chịu), `NONE` |

```java
TaxResult thue = RankQuestAPI.taxes().calculate(
        new TaxContext(TaxCategory.SHOP_BUY, baseAmount, quantity,
                AccountRef.playerWallet(name), AccountRef.serverTreasury(),
                "minecraft:diamond", name, Map.of()));

BigDecimal tongPhaiTra = thue.finalAmount();   // base + thuế nếu side=PAYER
BigDecimal thucNhan    = thue.finalAmount();   // base - thuế nếu side=RECEIVER
thue.exempt();   // người chơi thuộc diện miễn thuế (theo tên hoặc permission)
```

- Cấu hình mặc định: `config/rankquest/tax.json` (mua 3%, bán 1%, giao dịch người-người 2%,
  đấu giá 5%; chuyển khoản/thưởng tắt). Sửa file rồi `/core tax reload`.
- Ghi đè lúc chạy lưu ở bảng `core_tax_overrides` (không sửa file): `/core tax set|increase|decrease|reset`.
- Miễn thuế: `taxes.addExemption(name)` (theo tên) hoặc `taxes.addPermissionExemption(node)`
  + `taxes.exemptionResolver(...)` nếu module biết quyền của người chơi.
- Mọi thay đổi phát `TaxRateChangedEvent`; mọi lần thu phát `TaxCalculatedEvent` / `TaxCollectedEvent`
  và ghi `core_tax_history`.

### 7.3 Tài khoản: `EconomyService`

```java
AccountRef vi      = AccountRef.playerWallet(name);
AccountRef nganHang = AccountRef.bankAccount(name);   // dự phòng cho module banking
AccountRef quySever = AccountRef.serverTreasury();     // = server_bank hiện tại
AccountRef quyThue  = AccountRef.taxTreasury();

BigDecimal soDu = RankQuestAPI.economyService().getBalance(vi);
```

`deposit/withdraw/transfer` đều là wrapper của `TransactionService` nên cũng atomic + idempotent.
Các loại tài khoản khác (`BANK_ACCOUNT`, `SYSTEM_ACCOUNT`) nằm ở bảng `core_accounts`.

### 7.4 Sự kiện: `EventBus`

```java
var sub = RankQuestAPI.events().subscribe(CoreEvents.BeforeShopPurchaseEvent.class, e -> {
    if (biChan(e.playerName())) e.cancel("dang bi cam mua");
});
sub.unsubscribe();
```

Pre-event (`Before*`) huỷ được bằng `cancel(reason)`; post-event chỉ để nghe. Listener ném lỗi
**không** làm hỏng giao dịch; đệ quy bị chặn ở độ sâu 8.

### 7.5 Module: `ModuleService`

```java
RankQuestAPI.modules().register(ModuleDescriptor.builder("auction", "1.0.0")
        .requires("rankquest-core")
        .optional("rankquest-pet")
        .lifecycle(new ModuleLifecycle() {
            @Override public void onServerReady() { /* bật task định kỳ */ }
            @Override public void onServerStopping() { /* dọn dẹp */ }
        })
        .build());
```

- Thiếu `requires` → đăng ký **thất bại** (trả `false`), thiếu `optional` thì vẫn chạy.
- Service dùng chung: `registerService(id, Type.class, instance)` / `requireService(id, Type.class)`.
- Trạng thái module được lưu ở bảng `core_modules` (module id, version, api, trạng thái nạp).

### 7.6 Pet API (khung sẵn cho module pet)

```java
RankQuestAPI.pets().registerPetType(new PetType("wolf", "Sói", PetRarity.RARE, 100, List.of("bite")));
Pet pet = RankQuestAPI.pets().createPet(uuid, name, "wolf", null);  // pet đầu tiên tự active
RankQuestAPI.pets().addPetExperience(uuid, pet.petId(), 250);        // tự lên cấp + event
RankQuestAPI.pets().updatePetData(uuid, pet.petId(), "color", "blue");
```

`Pet` chỉ là dữ liệu; hành vi nằm ở `PetAbility` do module pet đăng ký. Dữ liệu lưu ở `core_pets`.

### 7.7 Lệnh admin

| Lệnh | Việc |
|---|---|
| `/core tax info` | xem toàn bộ danh mục thuế đang áp dụng |
| `/core tax set <danh mục> <phần trăm>` | đặt thuế % |
| `/core tax set <danh mục> fixed <point>` | đặt thuế tuyệt đối |
| `/core tax increase|decrease <danh mục> <số>` | cộng/trừ thuế hiện tại |
| `/core tax enable|disable <danh mục>` | bật/tắt một danh mục |
| `/core tax reset <danh mục>` | xoá ghi đè, quay về `tax.json` |
| `/core tax exemption add|remove <tên>` | miễn thuế theo người chơi |
| `/core tax reload` | nạp lại `tax.json` |
| `/core economy info` | số dư quỹ server + quỹ thuế |
| `/core economy balance <người chơi>` | số dư ví |
| `/core economy transactions [số dòng]` | lịch sử giao dịch gần nhất |

Tất cả đều yêu cầu admin RankQuest (OP **không** tự động là admin) và ghi audit log.

### 7.8 Migration & tương thích ngược

- Schema Core lên **v13** (thêm `core_accounts`, `core_transactions`, `core_tax_overrides`,
  `core_tax_exemptions`, `core_tax_history`, `core_pets`, `core_modules`). Migration chỉ **append**,
  có backup trước khi nâng, và có test `MigrationCompatTest` xác nhận dữ liệu cũ còn nguyên.
- Bảng Point cũ (`points_balance`, `transactions`, `economy_history`, `server_bank`) **giữ nguyên**;
  `EconomyManager` cũ vẫn dùng được → module chưa nâng cấp không vỡ.
- `rankquest-economyshop` đã chuyển sang `TransactionService`/`TaxService`: **không** tự tính thuế,
  giá mua/bán gốc không đổi, thuế mặc định tắt thì số Point y như trước 1.9.0.

---

## 8. Thuế: chuẩn hóa mức thuế, Pet modifier, routing và TNCN (v1.10.0)

### 8.1 Một luồng thuế duy nhất

| Giao dịch | Danh mục | Mức mặc định | Cơ sở tính | Bên chịu |
|---|---|---|---|---|
| Shop mua | `shop_buy_tax` | 0,5% | tổng giá trị đơn | người mua (payer) |
| Shop bán | `shop_sell_tax` | 0,5% | tổng tiền bán | người bán (receiver) |
| Tài Xỉu | `tx_tax` | 0,5% | **lợi nhuận ròng** `max(0, payout - stake)` | người thắng |
| `/pay` | `transfer_tax` | 0,5% từ **500.000** | số tiền chuyển | người gửi |
| Vé số | `lottery_tax` | 0,5% | tiền thưởng | người trúng |
| TNCN | `income_tax` | luỹ tiến 0/5/12/18% | số dư (định kỳ 3 ngày) | chủ ví |
| Ngân hàng | `bank_transfer_tax` | 0,5% (tắt sẵn) | số tiền chuyển khoản | người gửi |
| Tài sản | `wealth_tax` | tắt sẵn | số dư | chủ ví |
| Đấu giá | `auction_fee` | 5% | giá bán | người bán — **phí dịch vụ** |

Quy tắc: module **không** tự tính thuế, **không** tự trừ rồi gọi `TaxService` lần nữa.
`TaxCategory.normalize` nhận cả tên cũ (`shop_buy`, `transfer`, `auction`...) nên config/JSON cũ
vẫn chạy. Danh mục `auction_fee` bị đánh dấu `isFee()` nên **không** được Pet giảm.

### 8.2 Tài Xỉu: thuế trên lợi nhuận ròng

`modules/taixiu` dùng `TaxPort`:

```java
engine.setTaxPort(new CoreTaxPort());   // prod: Core TaxService + ghi sổ cái
// test thuần Java: TaxPort.legacy(config) hoặc không set -> dùng rules.taxPercent
```

`CoreTaxPort.taxOnWin(stake, grossPayout, player)` tính `base = grossPayout - stake`,
gọi `TaxService` với `tx_tax`, rồi `collect(...)` ghi giao dịch `tax_only` vào
`TransactionService` với idempotency key `taixiu:tax:<session>:<player>`.

### 8.3 Pet Tax Modifier

```java
// Pet Module (sau này) chỉ cần đăng ký provider:
RankQuestAPI.taxes().registerModifierProvider("pet", new TaxModifierProvider() {
    public String providerId() { return "pet"; }
    public Collection<TaxModifier> getModifiers(UUID playerId) {
        return List.of(new TaxModifier("pet:wolf:bite", TaxCategory.SHOP_BUY_TAX,
                new BigDecimal("0.10"), 10, "pet:wolf", true, "wolf-id", true));
    }
    // getModifiers(String name, UUID id) neu can ten
});
```

- Giảm theo **số thuế** (`tax * percent`), không đổi thuế suất; không bao giờ âm.
- Chỉ nhận modifier `active`, đúng danh mục, không thuộc `isFee`, và (nếu
  `pet_tax.require_active_pet`) thuộc **pet đang active** — Core lấy pet active qua
  `PetService.activePetIdOf(uuid)`.
- Chặn trần tổng: `pet_tax.maximum_reduction` (mặc định 50%), đổi bằng
  `/core tax modifier limit <phần trăm>`; tắt bằng `/core tax modifier off`.
- Không cài Pet Module → `providerIds()` rỗng → thuế bình thường, không lỗi.
- `calculateWithModifiers(uuid, amount, category, source)` dùng cho module cần tự hỏi trước.
- Provider ném lỗi bị bỏ qua + log WARN (không làm hỏng giao dịch).

### 8.4 RoutingPolicy (ServerBank / Burn)

```text
Thuế gốc 100.000  ->  Pet giảm 20%  ->  thực thu 80.000
80.000 x 70% = 56.000 vào server_bank
80.000 x 30% = 24.000 burn (huỷ khỏi nền kinh tế)
```

`/core tax routing <bank%> <burn%>` (tổng phải 100%). Ledger lưu đủ: `originalTax`,
`reduction`, `finalTax`, `serverBank`, `burn`, `modifierSources`, `transactionId`
(`core_tax_history` + `core_transactions`). `/tax info` đọc lại đúng các con số này.

### 8.5 TNCN định kỳ 3 ngày trên số dư

- `TaxConfig.income_tax`: `interval_days` (3), `minimum_balance` (500.000), `brackets`
  (500k/0%, 1M/5%, 2.5M/12%, trên 18%), `sources` (rỗng = không đánh TNCN tự động theo nguồn).
- Thu khi người chơi **vào server** (`ServerPlayConnectionEvents.JOIN` → `IncomeTaxService.onJoin`).
- Kỳ tính từ lần đầu thấy người chơi, nên đổi `interval_days` không làm thu 2 lần.
- Idempotent theo `(người choi, kỳ)`: transaction key `tax.income:<player>:<index>` +
  `UNIQUE(player_name, period_index)` ở `core_income_tax`.
- Dữ liệu cho GUI `/thue` (mỗi ô = một lần thu): `IncomeTaxRecord` gồm ngày thu, kỳ, số dư tính
  thuế, thuế gốc, Pet giảm, thực nộp, **số dư còn lại**.
- Lệnh admin: `/core tax income interval <ngày>`, `collect <player>` (ép thu), `sources <nguồn>`.

### 8.6 Nâng cấp `tax.json`

File v1/v2 được nâng lên **v3** khi khởi động: bổ sung danh mục còn thiếu, áp mức thuế chuẩn
0,5% cho Shop/Tài Xỉu/`/pay`/vé số, bật thuế toàn cục; các giá trị admin tự đặt cho mục khác
(vd `auction_fee`) được giữ nguyên. `TaxConfig.load(Path)` cho phép test quá trình nâng cấp.

### 8.7 Migration

Schema **v14** (append-only): thêm cột thuế chi tiết (`tax_original_decimal`,
`tax_reduction_decimal`, `tax_bank_decimal`, `tax_burn_decimal`, `tax_modifiers`,
`income_source`, `player_name`, `minimum_amount`) và bảng `core_tax_settings`,
`core_income_tax`, `core_income_tax_state`. Bảng Point cũ vẫn nguyên vẹn.
