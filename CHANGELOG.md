# Changelog

## 1.13.0 (v3)

### Sửa lỗi theo phản hồi server thật
- **Kẹt "Đang quay" gacha:** mọi exception trong luồng quay/animation trước đây làm cờ
  `PLAYING` kẹt vĩnh viễn (quay tiếp luôn báo "bạn đang quay"). Giờ: cờ có HẠN tự mở khoá
  (animationMaxTicks + 10s), luồng DB bọc try/catch (lỗi -> hoàn Key hoặc báo "đã lưu an
  toàn"), lịch animation bọc try/catch (lỗi -> dọn entity + trao thưởng + callback đúng 1 lần).
- **Rương/hiệu ứng animation kẹt hiển thị vĩnh viễn:** lệnh admin `/rq gachapet
  clearchests` quét MỌI dimension xoá entity có tag `rankquest_gacha_anim`; Vanilla
  tương đương: `/kill @e[nbt={Tags:["rankquest_gacha_anim"]}]`.
- **Chết cùng lúc nhận quà => mất item:** phần thưởng resolve player FRESH theo UUID lúc
  trao; player đang chết/respawn/offline -> GIỮ LẠI và trao lại khi respawn/join
  (hook AFTER_RESPAWN + JOIN). Không mất, không nhân đôi.
- **Cưỡi pet không nhảy lên nổi 1 block:** động lượng nhảy bị mất sau 1 tick (ref.vy
  không ghi kết quả jump) + auto-step gán ref.vy=0 ngay. Giữ đúng vật lý vanilla:
  Space nhảy ~1.8 block, auto-step ~1.25 block.
- **Cưỡi pet bay theo tầm nhìn (mới):** ngước lên = bay lên từ từ, cúi đầu = hạ từ từ
  (tỉ lệ pitch, vùng chết ±12°); Space vẫn = bay lên mạnh.
- **Tháo pet vẫn bị coi đang trang bị (bug gốc):** cờ equipped được Core ghi vào
  ATTRIBUTES nhưng module đọc METADATA -> luôn "đang trang bị". Giờ đọc cả hai, "0" ở
  bất kỳ nơi nào = đã tháo.
- **Prefix rank `[ dev ]` hỏng:** đã được `PrefixText` xử lý từ bản trước (giữ nguyên
  khoảng trắng, cắt theo ký tự nhìn thấy, không dính username); kiểm tra lại toàn bộ
  đường chat/tab/GUI - không còn đường cắt thô nào.

### Pet v3 (nâng cấp lớn)
- **Bỏ giới hạn cứng 20 pet/rarity:** `maxPerRarity: 0` = KHÔNG GIỚI HẠN (mặc định mới);
  vẫn đặt được trần mềm nếu muốn. "Đầy pool" = sở hữu hết pool gacha của bậc.
- **Pet tự sinh từ registry 1.21.11:** mọi entity hợp lệ (động vật, dân làng, quái,
  boss) thành pet - loại entity kỹ thuật (item, projectile, xp orb, marker...).
  Phân loại cấu hình được: `bossEntities`/`monsterEntities`/`animalEntities` + denylist.
  Pet mặc định + pet admin JSON LUÔN THẮNG (không ghi đè, không xoá pet người chơi).
- **Random chỉ số + buff ĐÚNG MỘT LẦN theo từng con pet (UUID):** random trong CÙNG
  transaction tạo pet, lưu vào `Pet.attributes` (stat.* + buff.*) - equip/unequip/
  relog/restart KHÔNG random lại. Nhóm A (động vật): chỉ số thấp, 0 buff; B (quái):
  trung bình, 1-2 buff; C (boss): cao, 3-4 buff mạnh, trọng số gacha thấp.
- **Chỉ số áp lên CHỦ NHÂN** qua AttributeModifier vanilla (MAX_HEALTH, ATTACK_DAMAGE,
  ARMOR, MOVEMENT_SPEED, ATTACK_SPEED) - modifier transient + Identifier đạo hàm từ
  petId (idempotent, không cộng dồn, không đụng modifier của hệ thống khác).
- **Buff theo instance:** GpBuffManager dùng đúng buff đã lưu; gỡ đúng modifier của mình;
  pet cũ chưa random giữ hành vi cũ (không random lại).
- **Gacha pool theo trọng số nhóm:** animal > monster > boss (config `gachaWeight`);
  `allowGacha` trong pet JSON quyết định pet có vào pool không; tỷ lệ Key 5/4/3% và tỷ lệ
  mở Key thành công theo từng loại Key giữ nguyên từ v2.
- **Pet JSON mở rộng:** `entityType` (bí danh `mob`), `group`, `allowGacha`,
  `randomStats`/`randomBuffs` (giữ tương thích spec).

### Thẻ đổi tên Pet + Shop VIP
- **Thẻ đổi tên Pet:** mua ở Shop VIP -> chuột phải nhập tên (qua chat, hỗ trợ &màu,
  hex &#FFAA00, unicode/icon, ≤32 ký tự nhìn thấy) -> chuột phải lần nữa đổi tên trên
  thẻ (CHƯA tiêu thẻ) -> Shift + chuột phải vào Pet CỦA MÌNH đang triệu hồi: ghi DB
  theo UUID pet TRƯỚC, thành công mới tiêu 1 thẻ, tên trên model cập nhật NGAY, giữ
  sau relog/restart. DB thất bại -> không tiêu thẻ.
- **Module mới `rankquest-vipshop`:** ô Shop VIP trong `/shopgui` (slot 5) + `/vipshop`.
  Sản phẩm thêm bằng JSON `config/rankquest/vipshop.json` (specialItem hoặc item
  vanilla, giá, maxPurchase, lore). Thanh toán Point qua EconomyCoreApi (transaction
  idempotent async), chặn spam click, kiểm số dư bất đồng bộ.

### Module mới
- **`/bothi <player> <point>`:** chuyển Point qua EconomyCoreApi (TRANSFER + thuế như
  /pay, ATOMIC); hỗ trợ hậu tố 5k/1.5m; broadcast toàn server khi >= `broadcastMinPoint`
  (cooldown riêng); người nhận phải online; chặn tự gửi/bot/spam.
- **`/antrom`:** móc Point người gần nhất (cùng dimension, ≤ maxDistance, không bot/
  chính mình); mặc định CHỈ 10% thành công (thất bại là chủ đạo); THẤT BẠI broadcast
  toàn server (kẻ trộm bị nới nhá, cooldown broadcast riêng); thành công: giao dịch
  ATOMIC, không vượt số dư mục tiêu, không tạo Point từ hư không; cooldown + giới hạn
  ngày; dimension cấm; thông báo riêng 2 bên.
- **`/anxin`:** kêu xin Point trong bán kính config (cooldown + giới hạn ngày, âm
  thanh). CHƯA có giao dịch tự động (đúng spec - chờ admin chốt cơ chế quyên góp);
  thông báo hướng dẫn người cho dùng `/bothi`.

### Help + Reset config
- **`/rq help`:** help tổng - liệt kê module ĐANG BẬT (nhóm lệnh đã đăng ký), mô tả,
  đường dẫn help riêng, phân trang. `/rq help <module>` dẫn tới help riêng.
- **Help riêng bổ sung:** gachapet, vipshop (bothi/antrom/anxin có sẵn khi tạo;
  taixiu/ah... giữ nguyên như cũ - không tạo trùng).
- **`/rq reset <module> [confirm]` + `/rq resetall confirm`:** reset config module về
  mặc định đóng gói trong JAR (KHÔNG lấy file đã sửa làm gốc); backup trước vào
  `config/rankquest/**/backup/`; reload lỗi -> tự ROLLBACK. Chỉ đụng config - tuyệt
  đối không đụng database/dữ liệu người chơi. Đã đăng ký: gachapet, vipshop, bothi,
  antrom, anxin, truyna, veso, top, auctionhouse.

### Kinh tế / an toàn
- Mọi giao dịch mới đi qua EconomyCoreApi/TransactionService (idempotency key riêng);
  kiểm số dư bất đồng bộ (không block server thread) ở antrom/vipshop.
- `updatePetAttributes` (Core): ghi nhiều attribute trong MỘT lần ghi DB.

# Changelog

## 1.12.9

Sửa 3 lỗi Pet (theo phản hồi server thật) — LOẠI BỎ HOÀN TOÀN sự phụ thuộc mixin:
- **Ẩn Pet = "xóa luôn pet, chỉ còn hiệu ứng":** cơ chế ẩn bằng packet tracking (mixin
  ChunkMap) bị xung đột bởi mod tối ưu (Lithium/Clumps...) trên server thật → hành vi
  không đoán trước. Thay bằng cơ chế CHẮC CHẮN không mixin: **Ẩn = thu hồi entity (chỉ
  hình ảnh) + cờ ẩn theo UUID (lưu DB)** — buff/attribute/dữ liệu GIỮ NGUYÊN, bấm Hiện
  Pet sinh lại đúng pet đang trang bị (kèm trang bị config); relog/restart giữ trạng thái.
  Đã xoá 3 file mixin + cấu hình (hết nguồn xung đột).
- **Tháo pet không mất:** deactivate/activate giờ đọc **DB-truth** (getActivePet trực tiếp
  trên thread DB) thay vì cache có thể trễ/rỗng → tháo là entity biến mất hẳn, không còn
  trạng thái kẹt.
- **Pet biết bay (ong, vẹt, allay, ghast, blaze...):** config `flyingMobs` — pet bay lượn
  3D sau vai chủ (không trọng lực, không đi bộ dưới đất), giữ va chạm. **Cưỡi pet bay:**
  Space = bay LÊN liên tục, thả ra lơ lửng êm, WASD điều khiển ngang. Đi bộ vẫn tự nhiên
  cho pet không bay.

## 1.12.8

Sửa 2 lỗi Pet (theo phản hồi server thật):
- **Nút Ẩn/Hiện Pet không hoạt động trên server thật:** mixin cũ dùng `@Shadow` field
  `entity` — cần refmap mà build không sinh nên transformation FAIL trên production
  (dev thì ổn). Fix: bỏ @Shadow hoàn toàn, đọc entity qua `@Accessor` (chuỗi được remap
  lúc build — đã xác minh trong jar: `entity` -> `field_18247`). Mixin giờ áp dụng được
  cả môi trường intermediary; nếu vẫn fail thì giảm cấp an toàn (required=false).
- **Tháo pet → pet biến mất rồi respawn cạnh người chơi (thoạt nhìn như "không tháo được"):**
  race cache — `deactivatePet` cập nhật DB async, tick vẫn thấy cache cũ "đang trang bị"
  nên sinh lại ngay. Fix: cập nhật cache ĐỒNG BỘ ngay khi activate/deactivate (đổi cờ
  equipped trong cache tại chỗ) — tick thấy đúng trạng thái tức thì, không respawn nữa.

## 1.12.7

Sửa "cưỡi rồi nhưng không điều khiển được":
- **Nguyên nhân:** đọc input người cưỡi qua field `xxa/zza` — các field này KHÔNG được cập
  nhật khi player là passenger. Từ 1.21.2+, client gửi `ServerboundPlayerInputPacket`
  khi ngồi trên vehicle và server đọc qua `ServerPlayer.getLastClientInput()` (record
  `Input`: forward/backward/left/right/jump/shift/sprint).
- **Fix:** điều khiển pet theo `getLastClientInput()` — WASD + Space + **Sprint (x1.6 tốc
  độ)** hoạt động đúng; bỏ reflection đọc field `jumping`.
- Phụ trợ: khi chủ đang cưỡi (bất kể vehicle nào) pet không còn "chạy trượt theo" — đứng
  chờ; startRiding thất bại sẽ có thông báo thay vì im lặng.

## 1.12.6

Sửa 2 bug cưỡi pet (theo phản hồi):
- **Pet chạy vòng liên tục không cưỡi được:** target "sau lưng" tính theo yaw camera —
  xoay camera là target đổi, pet chạy theo mãi. Giờ chỉ tính chủ **di chuyển thật** (đứng
  yên/xoay camera không tính); chủ đứng yên + pet đã gần điểm sau lưng (≤2.2 block) thì
  pet **đứng nghỉ** -> dễ click cưỡi.
- **Cưỡi lên rồi bị xường ngay:** `UseEntityCallback` bắn cho CẢ 2 tay — tay chính cưỡi
  lên, tay phụ thấy đã có passenger nên xường ngay. Giờ chỉ xử lý **main hand**; đang
  cưỡi thì click không làm gì (xường bằng Shift như vanilla).

## 1.12.5

- **Trao thưởng ĐÚNG LÚC (sửa "chưa quay xong đã phát quà"):** thưởng chỉ trao SAU khi
  animation mở rương kết thúc. Kết quả vẫn chốt + lưu trước để an toàn dữ liệu; nếu
  disconnect/restart GIỮA animation, phần thưởng đang chờ được trao NGAY tại sự kiện
  disconnect / server stopping - không mất, không nhân đôi.
- **Chuột phải Key = quay luôn:** không cần mở GUI (Shift + chuột phải = mở GUI xem tỷ
  lệ như cũ). Nút "BẮT ĐẦU QUAY" trong GUI vẫn hoạt động.
- **Nút QUAY x10 cho mỗi rương** (Thường/Shulker/Ender): trả 10x giá 1 lần (1 transaction),
  quay 10 kết quả cùng lúc, icon animation = phần thưởng giá trị nhất, tóm tắt kết quả
  một dòng (🔑 ×n · 💎 Point · ⛏ ×n · Rỗng ×n) sau khi mở xong.

## 1.12.4

- **Pet đi bộ TỰ NHIÊN (hết "dịch chuyển"):** di chuyển dùng `Entity.move` vật lý — có
  trọng lực, va chạm (không xuyên tường), rơi đúng vật lý, **tự nhảy** qua block 1 cao khi
  bị chặn (như mob vanilla); client tự animate chân theo delta vị trí. Không còn trượt/lơ
  lửng theo điểm hover.
- **Cưỡi pet (mới):** chuột phải lên pet (chỉ chủ) để cưỡi — WASD điều khiển, Space nhảy,
  Shift xuống. Tốc độ/lực nhảy trong config (`petRideEnabled`, `petRideSpeed` 0.6,
  `petRideJumpPower` 0.55). Pet đang bị cưỡi không tự đi theo; discard/respawn theo
  dimension vẫn hoạt động (passenger tự được nhả an toàn).

## 1.12.3

- **Pet di chuyển MƯỢT + BAY LƯỢN (theo yêu cầu):** bỏ kiểu nhảy 0.35 block mỗi 0.5s
  ("dứt dứt") — giờ pet di chuyển **mỗi tick** với tốc độ tỉ lệ khoảng cách (gần thì chậm
  êm, xa thì tăng tốc tối đa ~9 block/s), bay lơ lửng sau vai chủ (cao ~1.1 block + nhấp
  nhô sin nhẹ như đang bay), xoay theo chủ bằng lerp góc (không giật khi quay người).
  Bảo trì nặng (buff/sparkle/sweep/dimension) vẫn chu kỳ 10 ticks — không tăng chi phí
  DB/tick xử lý nặng.
- **Thu nhỏ pet = nửa người chơi:** attribute vanilla `SCALE` — mặc định **0.9 block**
  (≈ nửa player 1.8), tính theo chiều cao từng loại mob (rồng to thu về cùng kích thước
  with sói nhỏ). Config `petScaleHeight` (0 = tắt). Hitbox thay đổi chuẩn vanilla
  (refreshDimensions) nên không lọt tường.
- (Kèm theo từ bản chưa release trước đó) **Pet tuỳ chỉnh bằng file JSON**:
  `config/rankquest/pets.json` + `config/rankquest/pets/*.json`.

**Kiểm chứng:** build xanh, 471 test pass; `Attributes.SCALE` xác nhận tồn tại trong
1.21.11 mappings; di chuyển per-tick không đụng DB.

## 1.12.2

Bản vá khẩn theo log server thật (crash + pet kẹt cổng nether + pet JSON).

- **Sửa crash `ConcurrentModificationException` (server sập 00:15):** `GpPetController.tick`
  gọi `spawn()` (put vào map) ngay trong vòng lặp iterate `ACTIVE` (HashMap thường) ->
  CME. Giờ: map là `ConcurrentHashMap` + mọi yêu cầu sinh pet được **hoãn đến sau vòng
  lặp** (PendingSpawn) - không còn mutation trong iteration.
- **Sửa pet "kẹt vĩnh viễn ở cổng nether rồi sinh ra pet khác":**
  - **`sweepStrays` định kỳ 60s**: quét mọi level có người chơi, dọn MỌI entity có tag
    `rankquest_gachapet` không phải pet hợp lệ đang sống -> sạch pet sót sau crash, pet
    kẹt ở dimension khác, pet nhân bản qua cổng (trước đây chỉ dọn bán kính 64 quanh điểm
    spawn nên pet kẹt ở cổng không bao giờ được dọn).
  - **Cấm pet tự đi qua cổng**: set `portalCooldown` liên tục -> pet không bao giờ tự
    teleport/nhân bản qua nether portal; "đi qua cổng" do logic discard + respawn theo chủ
    (pet NoAI không thể tự dùng cổng - đây là hành vi đúng).
- **Sửa spam log `Failed to decode value '8' from field 'item_display': Not a string`:**
  1.21.11 yêu cầu `item_display` là STRING (`"fixed"`) thay vì int 8.
- **Sửa `no such table: gachapet_settings` lúc startup:** bot/fake-player có thể join
  TRƯỚC khi migration module chạy xong -> `loadAsync` giờ **tự tạo bảng** (CREATE TABLE IF
  NOT EXISTS) trước khi đọc - không còn race, không warning.
- **Mixin ẩn/hiện pet chống xung đột:** server thật có Lithium/Clumps... cũng đụng vào
  hệ thống tracking entity -> mixin có thể transform thất bại. Giờ `required: false` +
  ngừng thử sau lần fail đầu (tính năng ẩn/hiện giảm cấp an toàn, **không crash server**).
- **Pet tuỳ chỉnh bằng file JSON (mới):** `config/rankquest/pets.json` (file đăng ký) +
  folder `config/rankquest/pets/*.json` (mỗi file 1 pet, id riêng, độc lập, có `enabled`).
  Admin tự tạo/sửa pet (mob, độ hiếm, buff, trang bị, icon) - nạp lúc khởi động và
  `/rq gachapet reload`; file hỏng/id trùng bị bỏ qua + cảnh báo, không crash.

**Kiểm chứng runtime (dev server):** summon item_display string-mode -> 0 serialization
warning; boot `Done`; 471 test pass (+7 test GpPetFileLoader). Lệnh dọn khẩn cho server
đang chạy: `kill @e[tag=rankquest_gachapet]` (pet hợp lệ tự sinh lại, không mất dữ liệu).

## 1.12.1

- **Sửa lỗi serialization display entity (tái hiện từ bản 1.10/1.11):** format NBT
  `transformation` cũ `{quat:[...]}` KHÔNG còn được codec vanilla 1.21.11 chấp nhận, gây
  log `[EntityType] Serialization errors: Failed to decode value ... field
  'transformation'` (mất scale/xoay của rương animation). Đã đổi sang **list 4 float trực
  tiếp** `[x,y,z,w]` (format hợp lệ duy nhất còn lại ngoài `{axis, angle}`).
  Kiểm chứng runtime trên dev server: summon với format cũ → 1 warning; format mới → 0 warning.

## 1.12.0

Bản sửa lỗi + nâng cấp lớn: database sync, prefix rank, Gacha Pet v2, animation 8 rương,
buff/trang bị Pet theo cấp, `/pay` hậu tố K/M và **Ẩn/Hiện Pet trong GUI `/pet`**.

- **Database sync trên server thread (tận gốc):**
  - Cảnh báo `db.sync()` giờ chỉ đúng **caller thật** (trước đây luôn tự chỉ `DatabaseManager#sync`).
  - Loại bỏ toàn bộ query DB trên server thread: prefix/nametag rank chỉ đọc **cache**
    (preload async khi join/đổi rank), kho pet của GachaPet đọc **bất đồng bộ**
    (`GpOwnership.refreshAsync` - GUI mở khi có dữ liệu), trang bị/tháo pet và tạo rank từ vé
    chạy trên thread DB rồi quay lại server thread, `/pay` kiểm tra "đã từng vào server" async,
    AuctionHouse reconcile/scan-stale chạy trên thread DB. Boot 45s+ **0 cảnh báo sync**.
  - Không block server thread chờ SQLite; không tạo thread ngoài quản lý; transaction vẫn
    tuần tự trên thread DB duy nhất (chống race condition).
- **Lỗi prefix rank `[ dev ] jokhehe` → `[dejokhehe` (đã sửa):**
  - `PrefixText` mới: giữ 100% khoảng trắng bên trong prefix, mã màu luôn đi theo cặp
    (hỗ trợ cả hex `§x...`), bỏ chỉ ký tự `§` lở lửng cuối chuỗi (nguyên nhân "ăn" ký tự đầu
    của username), **không bao giờ xoá chữ**.
  - Chat: khoảng trắng phân tách là **component riêng** - prefix không dính username.
  - Nametag/tab: cắt theo **ký tự nhìn thấy** (không đếm mã màu), không cắt giữa cặp `§X`,
    luôn kết thúc `§r`. Màu/MiniMessage giữ nguyên.
- **Gacha Pet v2 (tỷ lệ + chống trùng + animation):**
  - **Tỷ lệ nhận Key thống nhất 3 rương: 5% Thường + 4% Trung Bình + 3% Thượng Cổ = 12%**
    (config `keyCommonPercent/keyUncommonPercent/keyRarePercent`); 88% còn lại chia Thẻ
    Point/Quặng/Rỗng **giữ nguyên tương quan trọng số cũ** (chuẩn hoá về 88%, không tăng
    giá trị kinh tế trung bình). Không còn dùng nhầm trọng số 60/30/10 cũ.
  - **Tỷ lệ nhận Pet mới giảm mạnh, config riêng từng loại Key** (mặc định 25%/15%/10%
    — trước đây mở Key luôn 100% nhận pet); trượt nhận item linh tinh/rỗng, thông báo rõ.
  - **Chống trùng tuyệt đối:** pet sở hữu bị loại khỏi pool; full 20/20 **không tiêu Key**;
    kết quả chốt + lưu DB (transaction) **TRƯỚC khi chạy animation** → disconnect/chết/
    restart giữa animation không mất thưởng, không nhân đôi; tạo pet thất bại → hoàn Key.
  - **Animation 8 rương** (config `animationChestCount`): xuất hiện lần lượt quanh người
    chơi → bay vòng tốc độ tăng dần → hội tụ, 7 rương phụ biến mất → rương chính phát sáng,
    rung, mở → item thưởng lơ lửng. Loại rương theo cấp Key: Thường=Chest, Trung Bình=
    Shulker, Thượng Cổ=Ender Chest. Display entity bằng NBT (không tạo block, không rác -
    có quét dọn entity sót khi restart). Config bật/tắt + trần ticks + trần particle.
  - **Animation mở Pet:** trứng xoay/phát sáng/rung → nứt → pet xuất hiện + lấp lánh
    (chỉ chạy sau khi transaction đã chốt phía server).
- **GUI `/pet` mới:** danh sách pet ĐÃ SỞ HỮU có **phân trang** (◀/▶/trang x/y/đóng), tổng
  sở hữu, pet đang trang bị ⭐, lore đầy đủ buff + chỉ số + trang bị; trang bị/tháo vẫn qua
  GUI xác nhận. Bộ sưu tập đầy không xoá/ghi đè pet cũ.
- **Buff Pet theo cấp:** Thường **0** buff potion, Trung Bình **1–2**, Thượng Cổ **2–3**
  (config `uncommonBuffMin/Max`, `rareBuffMin/Max`, trần amplifier theo cấp). Quản lý nguồn
  buff mới (`GpBuffManager` + `GpBuffPlan`): chỉ gỡ effect đúng trạng thái mình đã cấp
  (không xoá potion/beacon từ nguồn khác), không cộng dồn khi tháo/trang bị lại, reassert
  định kỳ, relog/chết/đổi dimension tự đồng bộ.
- **Trang bị hiển thị trên Pet (JSON):** `equipmentByRarity` + ghi đè `petEquipment` theo
  typeId; giáp/mũ/vũ khí gắn trực tiếp lên mô hình, drop chance 0, không đổi UUID/hitbox/AI;
  loại mob không hỗ trợ → bỏ qua an toàn. Restart không mất (tái áp mỗi lần spawn).
- **Lấp lánh Pet đang trang bị:** particle theo cấp (config số lượng/chu kỳ/bật-tắt),
  per-viewer, không spam (giới hạn particle + chu kỳ tối thiểu), dọn khi tháo/offline.
- **`/pay` hậu tố K/M:** `50k` = 50.000, `1m` = 1.000.000, `1.5m` = 1.500.000, `2.5k` =
  2.500 (không phân biệt hoa/thường, hỗ trợ dấu phẩy Việt Nam); từ chối số âm/0/NaN/
  Infinity/hậu tố sai/không nguyên/overflow; **không đổi thuế /pay**, vẫn qua
  EconomyCoreApi + TransactionService; thêm **cooldown 1 giây** chống spam; thông báo lỗi:
  "Số tiền không hợp lệ! Ví dụ: 50k, 1m, 1.5m".
- **Ẩn/Hiện Pet trong GUI `/pet` (mới):** nút ổn định slot 6 mọi trang; Ẩn chỉ ẩn HIỂN THỊ
  với chính chủ qua **per-viewer entity tracking** (mixin `ChunkMap$TrackedEntity#updatePlayer`
  + invoker remove/update để áp dụng ngay) — người khác vẫn thấy; pet vẫn equipped, buff/
  trang bị/particle-dữ-liệu giữ nguyên, không unequip/despawn/tạo entity. Trạng thái lưu
  **theo UUID** trong bảng `gachapet_settings` (migration module, append-only), giữ qua relog/
  restart/đổi pet/chết/đổi dimension; ghi DB chỉ khi đổi trạng thái (async); dọn cache khi
  disconnect. Pet sửa thêm: sinh lại pet sau relog (buff còn nhưng pet biến mất).
- **Nâng cấp `gachapet.json` v1 → v2 tự động** (backup `gachapet.json.bak-v1-*`): giữ nguyên
  mọi tuỳ chỉnh admin, bổ sung trường mới (tỷ lệ Key %, tỷ lệ nhận Pet, animation, buff,
  lấp lánh, trang bị, fillerMin/MaxCount); trường cũ không bị xoá.

**Test:** toàn bộ `./gradlew build` xanh — core 116, rank 21 (+8 PrefixText), gachapet 25
(+10 xác suất/buff mới), tổng 471 test pass (0 fail, 0 error); dev server boot `Done`, không lỗi mixin/runtime.

## 1.10.0

Hệ thống thuế tập trung cho toàn bộ RankQuest: chuẩn hóa mức thuế, gộp mọi luồng thuế về
`TaxService`, thêm **Pet Tax Modifier**, **RoutingPolicy (ServerBank/Burn)** và **thuế TNCN
định kỳ 3 ngày trên số dư** kèm GUI `/thue`.

- **Chuẩn hóa mức thuế** (đã rà soát toàn bộ source, không còn hệ thuế song song):
  - Shop mua **0,5%** (người mua trả) / Shop bán **0,5%** (người bán chịu) trên tổng giá trị đơn.
  - Tài Xỉu **0,5%** chỉ trên **lợi nhuận ròng** (`max(0, payout - tiền gốc)`); người thua không
    đóng thuế, tiền gốc cược không bị đánh thuế. Engine Tài Xỉu dùng `TaxPort` mới: thuế do
    Core tính + ghi sổ cái, `rules.taxPercent` cũ chỉ còn là fallback cho test thuần Java.
  - `/pay` **0,5% khi chuyển từ 500.000** (người gửi chịu, người nhận nhận đủ), dưới ngưỡng miễn thuế.
  - TNCN theo biểu lũy tiến: dưới 500.000 = 0%, 500.000–1.000.000 = 5%, 1.000.000–2.500.000 = 12%,
    trên 2.500.000 = 18% (tính từng phần thu nhập).
  - Phí đấu giá 5% được **phân loại là phí dịch vụ** (`auction_fee`, không phải thuế) nên Pet
    không giảm được; các khoản đóng góp vào quỹ server (vé số 20 Point) vẫn là phí, không phải thuế.
- **Thuế TNCN định kỳ 3 ngày**: xem số dư Point khi người chơi **vào server**, nếu đã đủ kỳ thì thu
  một lần theo biểu lũy tiến, gửi thông báo trong game, lưu `core_income_tax` (idempotent theo
  người chơi + kỳ, restart không thu lại). Nguời chơi mới được ân hạn trọn một chu kỳ.
- **GUI `/thue`**: mỗi ô là **một lần thu thuế**; lore hiện ngày thu, kỳ thuế, số dư tính thuế,
  thuế gốc, phần Pet giảm, số thực nộp và **số dư còn lại sau khi thu**. Kèm `/thue info`.
- **Pet Tax Modifier API** (chuẩn bị cho module Pet, không phụ thuộc vòng):
  `TaxModifier`, `TaxModifierProvider`, `TaxModifierService`, `registerModifierProvider(...)`,
  `calculateWithModifiers(uuid, amount, category, source)`. Giảm theo **số thuế phải nộp**
  (không phải giảm thuế suất), có `priority`, chỉ nhận modifier **của pet đang active / còn hiệu
  lực**, chặn trần tổng giảm (mặc định **50%**, đổi bằng `/core tax modifier limit`), không bao
  giờ để thuế âm và không áp dụng cho phí. Không cài Pet Module thì thuế vẫn chạy bình thường.
- **RoutingPolicy**: thuế **thực thu** (sau Pet) được chia **70% vào quỹ server, 30% burn**
  (`/core tax routing`); ledger ghi đủ `originalTax`, `reduction`, `finalTax`, `serverBank`,
  `burn`, `modifierSources`, `transactionId` ở `core_tax_history` + `core_transactions`.
- **Schema v14** (append-only): thêm cột thuế chi tiết cho `core_transactions`/`core_tax_history`,
  bảng `core_tax_settings`, `core_income_tax`, `core_income_tax_state`, cột `minimum_amount`.
- **Lệnh mới**: `/tax info|homnay|tuan|thang|lichsu`, `/thue`; admin `/core tax minimum`,
  `/core tax routing`, `/core tax modifier ...`, `/core tax income interval|collect|sources`.
- **Nâng cấp `tax.json` tự động** (v1/v2 → v3): bổ sung danh mục còn thiếu, áp mức thuế chuẩn
  0,5% và bật thuế; giá trị admin tự đặt cho các mục khác (vd phí đấu giá) được giữ nguyên.
- **Thông báo giao dịch** hiện thêm dòng "Pet giảm" khi thực sự được giảm thuế (Shop mua/bán).
- **Test**: thêm `PetTaxModifierTest` (12), `IncomeTaxTest` (9), `TransferTaxTest` (5),
  `TaxConfigUpgradeTest` (3); cập nhật `TransactionServiceTest`/`ShopTaxIntegrationTest` theo
  routing 70/30 và Tài Xỉu theo `TaxPort`. Toàn bộ **410 test pass**, `./gradlew build` xanh,
  dev server chạy schema v14 (`Done`), không lỗi.

## 1.9.0

Nâng `rankquest-core` thành **nền tảng dịch vụ dùng chung** cho mọi module hiện tại và sau này
(Tax, EconomyShop, Pet, Auction, Trading, Banking, Quest, Progression), đồng thời giữ nguyên
toàn bộ hành vi cũ.

- **TransactionService** (`RankQuestAPI.transactions()`): mọi giao dịch Point đi qua một cửa duy
  nhất — atomic trong một transaction SQLite, **idempotency key** chống trả tiền hai lần, kiểm tra
  số dư trước khi ghi, lịch sử tập trung ở `core_transactions`, rollback sạch khi lỗi, sự kiện
  `Before/Completed/Failed/BalanceChanged`, có biến thể async trên DB thread.
- **TaxService** (`RankQuestAPI.taxes()`): thuế runtime theo danh mục (`shop_buy`, `shop_sell`,
  `player_trade`, `auction`, `transfer`, `reward`, danh mục tự đăng ký) với percentage/fixed,
  sàn/trần, per-item, phía chịu thuế (payer/receiver), miễn thuế theo người chơi hoặc permission,
  bật/tắt toàn cục và từng danh mục, ghi đè lưu DB, `TaxResult` có cấu trúc. Mặc định mua 3%,
  bán 1%, chuyển Point 2%, đấu giá 5%, thưởng 0% (file `config/rankquest/tax.json`).
- **EconomyService** (`RankQuestAPI.economyService()`): tài khoản có loại (`PLAYER_WALLET`,
  `BANK_ACCOUNT`, `SERVER_TREASURY`, `TAX_TREASURY`, `SYSTEM_ACCOUNT`), đọc số dư, nạp/rút/chuyển
  đều qua TransactionService; bảng `core_accounts` (đã tạo sẵn quỹ thuế `tax-treasury`).
- **EventBus** (`RankQuestAPI.events()`): sự kiện Core có pre-event **huỷ được**, listener lỗi không
  làm hỏng giao dịch, chặn đệ quy; sự kiện cho transaction, thuế, shop (mua/bán), pet, module.
- **ModuleService** (`RankQuestAPI.modules()`): đăng ký module kèm version/API, kiểm tra dependency
  bắt buộc/tuỳ chọn, lifecycle `onRegistered/onServerReady/onServerStopping`, service registry
  chia sẻ giữa module, lưu trạng thái ở `core_modules`.
- **Pet API + storage** (`RankQuestAPI.pets()`): đăng ký `PetType`/`PetAbility`, tạo pet (pet đầu
  tiên tự active, giới hạn số pet), XP + lên cấp theo cấu hình, thuộc tính riêng, cooldown ability,
  dữ liệu ở `core_pets`; sẵn sàng cho module pet sau này.
- **PlayerService / StorageService / SchedulerService**: tra cứu online/offline name ↔ UUID, khoá
  đọc/ghi bền vững, chạy task trên server thread / DB thread / delay theo tick.
- **Migration schema v13** (chỉ append, có backup): `core_accounts`, `core_transactions`,
  `core_tax_overrides`, `core_tax_exemptions`, `core_tax_history`, `core_pets`, `core_modules`.
  Bảng Point cũ giữ nguyên nên module chưa nâng cấp vẫn chạy.
- **Lệnh admin mới**: `/core tax info|reload|enable|disable|set|increase|decrease|reset|exemption
  add|remove` và `/core economy info|balance|transactions` (yêu cầu admin RankQuest, có audit log,
  tab-complete danh mục + tên người chơi).
- **EconomyShop dùng Core tax/transaction**: mua/bán ở `/itemshop`, `/sellgui`, `/sell`,
  `/sellhand`, `/sellall`, hoàn tiền và đấu giá đều qua `TransactionService` — **không tự tính
  thuế lần nữa** (không double-tax), giá mua luôn > giá bán như cũ. Màn mua hiện thêm dòng
  *Tổng tiền hàng / Thuế / Phải trả* trước khi xác nhận; bán hiện số thuế đã trừ. Khi thuế tắt
  (mặc định trong `tax.json` cho từng danh mục) số Point y như 1.8.9.
- **Tài liệu**: thêm mục 7 trong `CORE.md` (API, ví dụ code, lệnh admin, migration) và trang wiki
  mới [Thuế giao dịch](docs/thue.html) (nav + thẻ ở trang chủ, ghi chú thuế trong `docs/shop.html`).
- **Sửa thứ tự nạp**: Fabric không bảo đảm entrypoint của `rankquest-core` chạy trước module
  khác (thực tế `rankquest-thachdau` chạy trước và crash `RankQuest core chua khoi tao`).
  `RankQuestAPI` giờ tự gọi `RankQuestMod.bootstrap()` khi có module hỏi API quá sớm; Core
  khởi tạo đúng một lần (idempotent, có khoá) nên không đăng ký trùng lệnh/sự kiện.
  Đã chạy thử dev server: 10 module nạp đủ, `Done (0.494s)`, không còn lỗi.
- **Test**: `TaxServiceTest` (9), `TransactionServiceTest` (12), `PetServiceTest` (8),
  `ModuleAndEventTest` (10) ở Core và `ShopTaxIntegrationTest` (7) ở EconomyShop; cập nhật
  `ApiVersionTest` (API 3) và `MigrationCompatTest` (schema v13 + dữ liệu cũ còn nguyên).
  `./gradlew build` xanh, toàn bộ test pass.

## 1.8.9

- `/sellgui`: thêm nút **"← Quay lại menu /shop"** (slot 45, hàng điều khiển). Bấm nút này
  sẽ trả toàn bộ vật phẩm đang đặt trong 45 ô bán về túi (qua `removed()`) rồi mở lại
  Shop Hub, không cần đóng GUI thủ công; module shop vắng mặt thì chỉ đóng GUI an toàn.
- Wiki GitHub Pages: thay `docs/shop.json` bằng **đúng bảng giá mặc định của module**
  `rankquest-economyshop` (10 danh mục, 450 vật phẩm, giá mua/bán theo công thức 0.967)
  thay cho bản admin upload trước đó, nên bảng giá trên wiki khớp với giá mod. Binding
  `#bang-gia` / `data-src="shop.json"` + `shop-prices.js` giữ nguyên và đã kiểm tra parse
  (450 dòng, 407 dòng có giá bán).

## 1.8.8

- Thêm module mới `rankquest-veso` (vé số cào hằng ngày):
  - Pool 400 vật phẩm hợp lệ/kiếm được (kiểm tra registry 1.21.11, không có item kỹ thuật).
  - 00:00 (Asia/Ho_Chi_Minh) sinh dãy 7 mục tiêu mới và lưu `veso_daily` (khóa `yyyy-MM-dd`)
    nên restart không sinh lại; `/rq veso reroll` cho admin sinh lại kèm audit log.
  - `/veso` mở GUI mua vé: 20 Point/vé, không giới hạn số vé, Point vào `server_bank`.
    Vé là Paper có CustomData `rq_veso_ticket`, `max_stack_size=1`, lore ngày phát hành/00:00.
  - 7 vật phẩm ẩn của vé sinh ngay lúc mua và lưu `veso_tickets` (không reroll được khi cào).
  - GUI cào 6x9: mục tiêu slot 10..16, 7 ô chưa cào slot 28..34, nút "Mở hết & Nhận thưởng"
    slot 49; chặn toàn bộ pickup/drag/shift-click.
  - So khớp multiset (thứ tự không quan trọng, trùng lặp tính đúng) và bảng thưởng
    0/10/30/200/2.000/25.000/250.000/2.000.000 Point (trần 2.000.000, cấu hình được).
  - Nhận thưởng: `claimed=1` atomic trước khi cộng Point, trả đủ Point, trừ quỹ máy chủ;
    quỹ thiếu vẫn trả đủ, quỹ về 0, ghi WARN log chi tiết và cảnh báo admin đang online.
  - Vé hết hạn 00:00 bị xoá khỏi túi khi vào server, khi kiểm tra định kỳ và khi chuột phải.
  - Thêm test: pool 400 item theo registry, luật multiset/thưởng, lưu mục tiêu qua restart,
    mua vé trừ Point + cộng quỹ, một lần nhận thưởng, thiếu quỹ, vé hết hạn.
- Dọn dẹp và sửa lỗi:
  - Gỡ bỏ Kill Bounty còn sót trong `rankquest-shop` (`/bounty`, `/ah kill`, GUI/repository/
    engine/clock/migration và test) — không còn đăng ký `/ah` trùng với module shop; truy nã
    vẫn do `rankquest-truyna` đảm nhiệm.
  - Bỏ `/rq taixiu bank`, chỉ giữ `/rq bank` hợp nhất; đổi mọi tiền tố `[Tài Xỉu]` trong
    output `/rq bank` (xem/thêm/rút/đặt) sang `[Ngân Hàng]`.
  - Sửa rò màu ký hiệu cuối của rank tự tạo: áp `§r` + màu/format mặc định của vé trước
    biểu tượng cuối nên mã màu người chơi đặt không lan sang icon.
  - `/sellall` chỉ bán mọi stack cùng loại với vật phẩm đang cầm trên tay chính; tay trống
    hoặc item không có giá thì báo lỗi rõ và không bán gì (bỏ chế độ bán sạch cả túi).
- Wiki GitHub Pages: thêm trang `docs/veso.html`, cập nhật nav toàn bộ trang, viết lại
  `docs/shop.html` theo 5 ô Shop Hub + nguồn giá `economyshop/shop.json` + `/sellall` mới,
  bỏ Kill Bounty khỏi tài liệu.
  - Giữ và nối lại bảng giá động `docs/shop-prices.js` + `docs/shop.json` vào `shop.html`
    (`#bang-gia` / `data-src`), đặt trong `<main>` đúng cấu trúc để giá tải được sau mỗi
    commit/release.
  - Thêm workflow `.github/workflows/pages.yml` deploy `docs/`: kiểm tra mọi `href`/`src`/
    `data-src` nội bộ tồn tại và `docs/*.json` parse được trước khi phát hành, nên asset
    hoặc JSON hỏng sẽ chặn deploy thay vì làm trang lỗi.

## 1.8.7

- Hợp nhất nguồn giá bán vào duy nhất `economyshop/shop.json`; `/sellgui`, `/sellhand`,
  `/sell` và `/sellall` chỉ đọc file này (không còn đọc `shop/sell.json` để giao dịch).
  Thêm lệnh `/sellhand` (alias `/sell`) và `/sellall` không tham số = `inventory`.
- Quy đổi toàn bộ giá bán theo công thức `sell = round_half_up(buy * 0.967)`, luôn nhỏ
  hơn `buy` (tối đa `buy - 1`); giữ nguyên toàn bộ giá mua v1.8.6. Ví dụ diamond
  1344/1300, coal 50/48, iron_ingot 134/130, cobblestone 9/8, wheat 27/26.
- Gộp đủ 10 item của `sell.json` cũ theo registry ID (thêm lại `minecraft:netherite_ingot`
  500/484); giữ 10 danh mục, 449 sản phẩm cũ + 1 item legacy = 450 sản phẩm, không trùng
  `item + component`, 43 sách phù phép vẫn mua-only.
- Thêm `ShopPriceMigration`: backup `shop.json.bak-v1.8.6` trước khi ghi, tạo marker
  `.pricing-v2`, idempotent; không đổi metadata/category/field lạ; parser từ chối
  `sell >= buy` và giá NaN/Infinity. Backup dữ liệu trước migration tại
  `modules/economyshop/backup/shop-v1.8.6.json`.
- Cập nhật test giá, migration, `/sellhand`, `/sellgui`, idempotency thanh toán, reload;
  thay test chống arbitrage recipe cũ bằng test công thức giá mới; cập nhật PRICE-TABLE,
  README và gói config `rankquest_survival_fast_plus_1.21.11_config_fixed.zip`.

## 1.8.6

- Cập nhật cấu hình shop mặc định sang hồ sơ Survival FAST+ đã sửa & tối ưu (10 danh mục, 449 vật phẩm):
  - Chuyển đúng schema `shop.json` mà `rankquest-economyshop` đọc (bản zip cũ dùng schema đề xuất không được nạp).
  - Sửa item không tồn tại trong 1.21.11: `minecraft:chain` -> `minecraft:iron_chain`; bỏ `bamboo_sapling`.
  - Sửa sách phù phép: `curse_of_binding`/`curse_of_vanishing` -> `binding_curse`/`vanishing_curse`;
    bổ sung đủ 43 sách cấp tối đa vanilla (thêm `lunge 3`, `wind_burst 3`); sách chỉ mua, không bán lại.
  - Bỏ shulker box (17 món), `enchanted_book` trơn vô dụng, các món tiến trình/end-game khỏi shop.
  - Cân bằng giá bán: 20–22% giá mua với đồ thường, 6–12% với nông sản để chống mua hạt/cây rồi trồng bán;
    sửa vòng arbitrage `hay_block`/`glowstone`; đưa giáp/công cụ lên trên giá nguyên liệu chế tạo.
  - Sửa `config.json`/`sell.json` đúng hành vi module: không tự bán khi đóng GUI, túi đầy thì drop.
  - Xuất kèm gói `rankquest_survival_fast_plus_1.21.11_config_fixed.zip` có sẵn `config/rankquest/economyshop/shop.json`
    và toàn bộ JSON/YAML metadata đã đồng bộ.
- Cập nhật `PRICE-TABLE.md`, README module và test dữ liệu shop (registry 1.21.11, 43 sách max level,
  không trùng item+component, chống arbitrage recipe, giá bán/giá mua).

## 1.8.5

- Sửa TOP cấp/thu rank:
  - Đồng bộ snapshot + cấp/thu rank chạy hoàn toàn trên thread DB (không còn `db.sync`
    trên server thread, tránh timeout 15s làm mất cấp/thu rank).
  - Nếu module rank chưa sẵn sàng lúc startup, TOP retry mỗi giây thay vì bỏ qua tới
    lần refresh sau.
  - Log rõ lỗi khi cấp/thu rank thất bại; `RankQuestAPI.topRankHook` được đánh dấu
    `volatile` để thread DB thấy ngay.
  - Thêm `TopRankSync` + test cho các trường hợp cấp mới, rơi top (thu trước khi cấp),
    đổi hạng và giữ nguyên hạng.
- Sửa Tài Xỉu bị khóa phiên sau thời gian offline/phiên trống quá hạn:
  - `renewEmptySession` nhảy qua đủ số chu kỳ để `lockAt > now` ngay lập tức thay vì
    cộng 1 duration mỗi giây (trước đây offline càng lâu càng kẹt khóa cược).
  - Thêm test hồi quy offline 1 giờ: phiên mở lại ngay và đặt cược được.

## 1.8.4

- Sửa lỗi số dư Point cũ không hiển thị ở `/point`, `/itemshop` và giao dịch shop sau khi
  nâng cấp: core tự đồng bộ `points_balance.balance` (integer cũ, `/top` đang đọc) sang
  `balance_decimal` (API thập phân mới) khi khởi động, không ghi đè số dư decimal hợp lệ.
- Các API Point integer (`addSync`, `subtractSync`, `setSync`, `transferSync`,
  `subtractUpToDirect`, ...) giờ cập nhật đồng thời cả `balance` và `balance_decimal`,
  giữ nguyên phần lẻ khi trộn với API thập phân.
- Thêm test hồi quy cho backfill số dư cũ và đồng bộ hai cột số dư.

## 1.8.3

- Thêm module `rankquest-economyshop` (jar riêng) thay thế phần mua/bán vật phẩm của
  `rankquest-shop`:
  - Đăng ký Shop Hub slot 2 (`eco-shop`, ô 3) và slot 3 (`eco-sell`, ô 4); slot 4 để trống.
  - `/itemshop`: danh mục -> danh sách vật phẩm (28 ô/trang) -> chọn số lượng và xác nhận
    mua bằng Point; hỗ trợ sách phù phép tối đa vanilla và thuốc.
  - `/sellgui`: 45 ô đặt đồ, thanh điều khiển hiển thị tổng tạm tính và nút Bán; chỉ bán
    khi bấm nút; đóng GUI/ngắt kết nối/chết/mở menu khác đều trả lại đồ.
  - `/sell`, `/sellall hand|inventory|<item>`; một khóa theo người chơi cho mọi giao dịch.
  - Chỉ bán item sạch; Shulker Box bán nội dung có giá, giữ nguyên item không bán được và
    bán thân box; giữ màu/custom name/lore/components.
  - Cấu hình `economyshop/shop.json` mặc định đầy đủ 10 danh mục, 469 vật phẩm, giá theo
    mốc cũ + quy tắc `sell ≈ 20–25% buy`; kiểm tra ID/trùng lặp/giá và test chống arbitrage
    theo recipe vanilla.
  - `/rq economyshop reload` chỉ dành cho admin.
- Gỡ khỏi `rankquest-shop`: `/sell`, `/sellgui`, `SellConfig`, `SellEngine`, `SellGui`,
  `SellCommands`, `ShulkerSellEngine`, `NormalShopGui`, `NormalShopCategory`, `sell.json`
  và test liên quan.

## 1.8.2

- Bán Shulker Box đệ quy trong `/sell` và `/sellgui`: chỉ bán item con có giá, giữ
  nguyên item không bán được bên trong box, không bao giờ bán/xóa bản thân Shulker Box.
- Hỗ trợ Shulker Box lồng nhau tối đa 8 lớp; validate toàn bộ dữ liệu trước khi sửa
  inventory; cộng Point durable trước rồi mới cập nhật/xóa item; trả Shulker Box đã
  cập nhật về túi hoặc drop an toàn nếu túi đầy; chống double-sell theo người chơi.

## 1.8.1

- Slot 1 của `/shopgui` là Set Shop Rank, gọi handler dùng chung của `/rank` để
  mở trực tiếp `RankGui` hiện có (không tạo GUI/hệ thống Rank mới).
- Slot 2 và `/shopvip` mở thẳng GUI mua vé/rank VIP qua `openVipPurchaseGui`,
  bỏ menu lựa chọn Shop VIP trung gian.
- Bảo vệ slot `0`/`1` và các ID nội bộ (`rank`, `vip-rank`, ...); module ngoài chỉ
  được đăng ký slot `2..4` (ô 3–5).
- Cập nhật test registry, README và module ví dụ `rankquest-customshop` sang slot 2.

## 1.8.0

- Rework `rankquest-shop` thành Shop Hub dạng Hopper 5 ô tại lệnh mới `/shopgui`
  (`/shop` vẫn là alias). Ô 1 dành cho Shop module khác đăng ký, ô 2 là Shop VIP
  hiện có, các ô chưa đăng ký hiển thị trạng thái chưa khả dụng.
- Thêm API công khai `ShopRegistry`, `ShopEntry`, `ShopOpenHandler`,
  `RankQuestShop.getRegistry()` cho phép module ngoài đăng ký/hủy Shop theo ID,
  slot 0..4, chống trùng ID/slot, bảo vệ Shop VIP nội bộ và chạy handler đúng
  server thread, có bắt lỗi để không crash.
- Giữ nguyên toàn bộ GUI, giá Point, quyền lợi và cơ chế mua của Shop VIP.
- Thêm tài liệu API trong `modules/shop/README.md` và module ví dụ
  `examples/rankquest-customshop`.
- Bỏ module `rankquest-cosmetic` khỏi repo và danh sách module build.

## 1.7.3

- Viết lại Shop vật phẩm theo phong cách category GUI.
- Thêm mua theo số lượng 1, 16 và 64 bằng Point thập phân.
- Cập nhật Shop Hub 54-slot với viền kính màu riêng cho từng shop.
- Cải thiện Auction House border và nút quay lại `/shop`.

## 1.7.2

- `/shop` đổi thành rương đôi 6 ô:
  - ô 11: Shop Rank;
  - ô 13: Shop VIP;
  - ô 15: Auction House;
  - ô 20: Kill Bounty;
  - ô 22: Shop vật phẩm thường;
  - ô 24: Sắp ra mắt.
- Không xóa dữ liệu/database cũ khi nâng cấp; các migration vẫn additive.
- Quest rotation dùng task DB bất đồng bộ thay vì `db.sync` trên server thread.
- Shutdown Thách đấu flush trực tiếp trước DB đóng để không bỏ task DB.

## 1.7.1

- `/shop` giờ có Shop VIP ở ô 11, Shop vật phẩm thường ở ô 13.
- Thêm cửa hàng mua vật phẩm bằng Point thập phân chính xác.
- `/sell` và `/sellgui` thuộc Shop vật phẩm thường.
- Ô 15 đổi thành “Sắp ra mắt”.
- Auction House và Kill Bounty vẫn truy cập bằng `/ah` và `/bounty`.

## 1.7.0

- Thêm Auction House, Kill Bounty và `/sell`, `/sellgui` trong module shop.
- Thêm server bank dùng chung trong core và migration Tài Xỉu idempotent.
- Auction thuế 5%, bounty thuế 6%, escrow và hoàn tiền restart-safe.
- Thêm migration, GUI 3 ô, lệnh `/ah`, `/bounty`, `/sell` và `/sellgui`.

## 1.6.0

- Hỗ trợ Point thập phân chính xác bằng `BigDecimal`, lưu TEXT trong SQLite để không
  mất phần thập phân.
- `/balance`, `/me`, `/pay`, `/rq admin give|take|set` hỗ trợ dấu phẩy nhập
  (`23324,234422`) và hiển thị theo định dạng tiếng Việt.
- Thêm migration additive v10/v11, giữ tương thích API và dữ liệu Point cũ.
- Tối ưu TOP/rank/quest/shop, module `rankquest-shop` và các chỉ số perf DB.

## 1.5.0

- Them module moi `rankquest-thachdau` (`/thachdau`): thach dau PvP 1v1 cuoc Point.
  - Lenh nguoi choi: `/thachdau <player> <point>`, `chapnhan`, `tuchoi`, `huy`, `info`;
    admin: `/rq thachdau bat|tat|huy <player>|trangthai|reload` (audit ca DENIED).
  - Loi moi chi trong RAM, het han theo config; nut [Chap nhan] chi co ClickEvent khi
    nguoi nhan du Point, lenh luon kiem tra lai moi dieu kien.
  - Tien: pool = 2*amount, fee = (pool*feePercent+50)/100 lam tron, prize = pool - fee;
    hoa/huy/khoi dong lai khong thu phi. Moi buoc dung khoa idempotency
    `thachdau:stake|refund|prize:<id>:<NameKey>` + tra cuu tri-state trong `transactions`.
  - Ket thuc exactly-once bang `UPDATE ... WHERE state='ACTIVE'`; khoi phuc sau crash
    khong bao gio tru them tien (STAKING -> hoan + CANCELLED, ACTIVE -> DRAW hoan tien,
    FINISHED thieu thuong -> tra not), thu lai moi tick khi thanh toan loi.
  - Thua khi: bi doi thu giet, chet do nguyen nhan khac (ke ca nguoi thu ba), thoat game,
    no totem (Mixin `LivingEntity.checkTotemDeathProtection`, require = 0). Hoa khi het gio,
    hai nguoi cung thua trong mot tick, doi creative/spectator, admin huy, server restart.
  - Thanh dem nguoc rieng cho hai nguoi (neo nanoTime, chi gui goi khi so giay doi),
    am thanh phat rieng tung nguoi qua registry id (id sai chi tat rieng am do).
  - Migration rieng `thachdau_duels` + `thachdau_settings`; module o trang thai DONG neu
    migration/khoi phuc loi (log + audit + bao admin).
- Khong doi mot dong nao trong `core/`, `taixiu/` va cac module cu; chi them module moi,
  include trong `settings.gradle` va tang `version.txt`.

## 1.4.0

- Webhook ket thuc phien gui chi tiet dat cuoc: `session.bets` gom `name`, `side`, `stake`,
  `result` (WIN/LOSE/REFUND), `payout`, `profit` (lai/lo thuc te, da tru thue), kem
  `betCount`/`betsShown`; toi da 50 dong de payload luon duoi 16 KiB. Discord nhan them
  field "Dat cuoc" (`Mia: XIU 100 → +90`, toi da 10 dong).
- Them `includeBetDetails` trong `webhook.json` (mac dinh `true`) de bat/tat danh sach nay.
- Su kien `predetermined` van chi gui ket qua ngay khi mo phien (khong kem danh sach cuoc).

## 1.3.0

- Module tai xiu: thanh dem nguoc duoc ve lai tu mot nguon su that duy nhat
  (`DisplayState` + `DisplayBus` + `CountdownRenderer` + `BossbarRenderer`) tren server
  thread, chi gui goi khi noi dung doi; het canh dong ho nhay lui khi gia han phien trong,
  khi dong ho tuong bi chinh, hay khi tra thuong bi ket. Trang thai OPEN dem toi `lock_at`,
  LOCKED dem toi `closes_at`, RESULTED hien "Dang tra thuong".
- An seed mac dinh: `config/rankquest/taixiu/config.json` co `fairness.exposeSeed` (mac
  dinh `false`, config cu thieu khoi nay van chay). Khi an, seed_hash/seedHex khong con xuat
  hien trong chat, bossbar, `/taixiu info|lichsu|luatchoi`, `/taixiu verify`, webhook,
  log/audit/exception/`toString()`. DB van luu seed de tinh xuc xac va de admin kiem tra.
- `exposeSeed = true` khoi phuc hanh vi cu (cong bo seed_hash khi mo phien, seed sau khi tat
  toan, truong seed trong webhook, cau "provably fair" trong luatchoi/README).
- Them lenh admin `/rq taixiu verify <phien>`: tinh lai xuc xac tu seed trong DB, chi in
  KHOP / KHONG KHOP / ADMIN CAN THIEP kem xuc xac, khong in seed; audit ca lan bi tu choi.
  Lenh `/taixiu verify` cua nguoi choi chi con dung khi `exposeSeed = true`.
- Webhook: them su kien tuy chon `predetermined` (mac dinh TAT). Khi bat, ket qua duoc chot
  ngay luc mo phien va day webhook `session.predetermined` kem xuc xac/tong/ket qua (khong
  co seed khi an seed). Canh bao: payload nay tiet lo ket qua truoc khi dong cuoc, chi bat
  cho endpoint tin cay; `setresult` cua admin van co the ghi de ket qua cuoi cung.
- Ket qua cua phien duoc giu lai tu luc mo phien, nen doi `rules.disableSpecial` giua phien
  khong lam ket qua cuoi cung lech voi ket qua da chot.
- Tai lieu `modules/taixiu/README.md`: muc "Fairness and seed exposure" va mo ta su kien
  webhook moi.

## 1.1.0

- Tuong thich nguoc voi rankquest-core 1.0.0.
- Them API version va co che require API.
- Them transaction scope va migration additive cho module.
- Bo sung giao dich Point an toan, replay idempotency va chan tran.
