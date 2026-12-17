# RankQuest

RankQuest is a server-side Fabric mod suite for Minecraft 1.21.11 and Java 21.
Install `rankquest-core` first, then add only the feature modules you want.

## Artifacts

The current source version is **1.8.7**. Each artifact has its own GitHub
Release and downloadable JAR:

| Artifact | Description | Release |
| --- | --- | --- |
| `rankquest-core` | Shared API, permissions, configuration, SQLite storage, and Point economy | [Core 1.2.0](https://github.com/obotkkkk/rankquest/releases/tag/rankquest-core-v1.2.0) (unchanged) |
| `rankquest-quest` | Daily and weekly quests | [Quest 1.2.0](https://github.com/obotkkkk/rankquest/releases/tag/rankquest-quest-v1.2.0) (unchanged) |
| `rankquest-rank` | Server ranks and tickets | [Rank 1.2.0](https://github.com/obotkkkk/rankquest/releases/tag/rankquest-rank-v1.2.0) (unchanged) |
| `rankquest-top` | Player statistics and leaderboards | [Top 1.2.0](https://github.com/obotkkkk/rankquest/releases/tag/rankquest-top-v1.2.0) (unchanged) |
| `rankquest-truyna` | Player bounty feature | [Truy Nã 1.2.0](https://github.com/obotkkkk/rankquest/releases/tag/rankquest-truyna-v1.2.0) (unchanged) |
| `rankquest-shop` | Modular Shop Hub API (`/shopgui`), VIP rank shop, auction, bounty | Source build |
| `rankquest-economyshop` | Item shop (`/itemshop`), sell GUI (`/sellgui`), `/sell`, `/sellhand`, `/sellall` | Source build |
| `rankquest-taixiu` | Point-based Tài Xỉu game with a stable countdown bar, hidden-by-default seed, and optional webhooks | [Tài Xỉu 1.4.0](https://github.com/obotkkkk/rankquest/releases/tag/rankquest-taixiu-v1.4.0) |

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
- `/sellgui` - GUI bán vật phẩm; `/sell` / `/sellhand` bán đồ đang cầm;
  `/sellall [hand|inventory|<item>]`. Tất cả đọc giá bán từ `economyshop/shop.json`
  (không đọc `shop/sell.json`). Shulker Box được bán đệ quy nội dung có giá và giữ lại
  item không bán được.
- `/ah` - Auction House; `/ah sell [point] [amount]`, `/ah claim`, `/ah cancel [id]`.
- `/bounty` hoặc `/ah kill [player] [point]` - treo, nhận và huỷ Kill Bounty.
- `/rq bank xem|them|rut|dat [point]` - quỹ server dùng chung, chỉ admin.
