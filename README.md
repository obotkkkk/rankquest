# RankQuest

RankQuest is a server-side Fabric mod suite for Minecraft 1.21.11 and Java 21.
Install `rankquest-core` first, then add only the feature modules you want.

## Artifacts

The current source version is **1.11.0**. Each artifact has its own GitHub
Release and downloadable JAR:

| Artifact | Description | Release |
| --- | --- | --- |
| `rankquest-core` | Service layer: economy, atomic transactions, runtime tax, events, modules, pets, storage, scheduler, permissions, SQLite | Source build |
| `rankquest-quest` | Daily and weekly quests | [Quest 1.2.0](https://github.com/obotkkkk/rankquest/releases/tag/rankquest-quest-v1.2.0) (unchanged) |
| `rankquest-rank` | Server ranks and tickets | [Rank 1.2.0](https://github.com/obotkkkk/rankquest/releases/tag/rankquest-rank-v1.2.0) (unchanged) |
| `rankquest-top` | Player statistics and leaderboards | [Top 1.2.0](https://github.com/obotkkkk/rankquest/releases/tag/rankquest-top-v1.2.0) (unchanged) |
| `rankquest-truyna` | Player bounty feature | [Truy Nã 1.2.0](https://github.com/obotkkkk/rankquest/releases/tag/rankquest-truyna-v1.2.0) (unchanged) |
| `rankquest-shop` | Modular Shop Hub API (`/shopgui`), VIP rank shop, auction house | Source build |
| `rankquest-economyshop` | Item shop (`/itemshop`), sell GUI (`/sellgui`), `/sell`, `/sellhand`, `/sellall` | Source build |
| `rankquest-taixiu` | Point-based Tài Xỉu game with a stable countdown bar, hidden-by-default seed, and optional webhooks | [Tài Xỉu 1.4.0](https://github.com/obotkkkk/rankquest/releases/tag/rankquest-taixiu-v1.4.0) |
| `rankquest-veso` | Daily scratch-off lottery (`/veso`): 7 hidden items vs 7 daily targets, up to 2,000,000 Point | Source build |
| `rankquest-gachapet` | CS:GO-style gacha chest + pet entity system (60 pets × 3 tiers), `/pet` inventory, tax-reducing buff via Pet modifier API | [Gacha Pet 1.11.0](https://github.com/obotkkkk/rankquest/releases/tag/v1.11.0) |
| `rankquest-auctionhouse` | Auction House 6×9 GUI (`/ah`): sell BIN, atomic purchases via EconomyCoreApi, pending-item storage, history, soulbound blacklist | [Auction House 1.11.0](https://github.com/obotkkkk/rankquest/releases/tag/v1.11.0) |

Download the JAR and README asset from each release. Put the core JAR and the
selected module JARs in the server's `mods/` directory. Feature modules require
RankQuest Core; Tài Xỉu requires core 1.1.0 or newer.

## Build from source

```sh
./gradlew build
```

Core source is in `core/`; optional feature projects are in `modules/`. Gradle
includes a feature project when its directory is present. See [CORE.md](CORE.md),
[SPEC.md](SPEC.md), and [TEST.md](TEST.md) for additional project documentation.

Point amounts use exact decimal values. Enter Point with a comma for Vietnamese
decimal input, for example `23324,234422`. Supported player/admin commands include
`/balance`, `/me`, `/pay`, `/rq admin give`, `/rq admin take`, and `/rq admin set`.

Shop commands:

- `/shopgui` (hoặc `/shop`) - mở Shop Hub dạng Hopper 5 ô.
- Ô 1 (slot 0) là Set Shop Rank, mở trực tiếp GUI `/rank`; ô 2 (slot 1) là Shop VIP,
  mở thẳng GUI mua VIP; 3 ô còn lại chưa đăng ký hiển thị trạng thái chưa khả dụng.
- Module khác có thể đăng ký Shop vào slot 2..4 qua API trong `modules/shop/README.md`.
- `/shopvip` - mở thẳng GUI mua VIP; `/shopvip list` - xem loại vé.
- `/itemshop` - shop mua vật phẩm theo danh mục.
- `/sellgui` - GUI bán vật phẩm (có nút quay lại menu `/shop`); `/sell` / `/sellhand` bán đồ đang cầm;
  `/sellall [hand]` chỉ bán mọi stack **cùng loại** với vật phẩm đang cầm trên tay chính
  (tay trống/item không có giá -> báo lỗi, không bán gì). Tất cả đọc giá bán từ
  `economyshop/shop.json` (không đọc `shop/sell.json`). Shulker Box được bán đệ quy nội
  dung có giá và giữ lại item không bán được.
- `/ah` - Auction House; `/ah sell [point] [amount]`, `/ah claim`, `/ah cancel [id]`.
- `/rq bank xem|them|rut|dat [point]` - quỹ server dùng chung, chỉ admin. Kill Bounty
  (`/bounty`, `/ah kill`) đã bị gỡ khỏi module shop; truy nã dùng `rankquest-truyna`.

Core service commands (admin, module `rankquest-core`):

- `/thue` - GUI thuế TNCN: mỗi ô là một lần thu, lore có ngày thu, số thuế và số dư còn lại.
- `/tax info|tuan|thang|lichsu` - thuế đã nộp theo từng loại, tổng gốc, Pet giảm, thực nộp,
  phần vào ServerBank và phần đã burn.
- `/core tax info|reload|enable|disable|set|increase|decrease|reset|exemption add|remove|minimum`
  - xem và chỉnh thuế giao dịch lúc chạy. Mặc định mới: Shop mua/bán **0,5%**, Tài Xỉu **0,5%
  trên lợi nhuận ròng**, `/pay` **0,5% từ 500.000**, vé số 0,5%, đấu giá 5% (phí dịch vụ).
- `/core tax routing <quỹ server %> <burn %>` - phân bổ thuế thực thu (mặc định 70/30).
- `/core tax modifier on|off|limit <phần trăm>` - bật/tắt và chặn trần giảm thuế bằng Pet (mặc định 50%).
- `/core tax income interval <ngày>|collect <người chơi>|sources <nguồn>` - chu kỳ TNCN trên số dư
  (mặc định 3 ngày/lần, thu khi người chơi vào server), ép thu và cấu hình nguồn thu nhập chịu thuế.
- `/core economy info|balance <tên>|transactions [số dòng]` - quỹ server, quỹ thuế, số dư và
  lịch sử giao dịch tập trung (`core_transactions`).
- Thuế/giá mặc định nằm ở `config/rankquest/tax.json` + `config/rankquest/pets.json`;
  ghi đè lúc chạy lưu trong DB nên restart không mất.
- API cho module: `RankQuestAPI.taxes()`, `.transactions()`, `.economyService()`, `.events()`,
  `.modules()`, `.players()`, `.pets()`, `.storage()`, `.scheduler()` (API version 3,
  xem [CORE.md](CORE.md) mục 7).

Lottery commands (`rankquest-veso`):

- `/veso` - mở GUI mua vé số (20 Point/vé, không giới hạn số vé, Point vào quỹ server).
- Chuột phải vé trong túi - mở GUI cào 7 ô và đối chiếu 7 vật phẩm mục tiêu của ngày.
- `/veso info` - xem dãy mục tiêu, bảng thưởng và số dư Point.
- `/rq veso reload|reroll|status` - nạp lại cấu hình / sinh lại dãy mục tiêu hôm nay.
- Vé chỉ dùng trong ngày: hết hạn 00:00 (Asia/Ho_Chi_Minh) và bị xoá khỏi túi tự động.
