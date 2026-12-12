# RankQuest

RankQuest is a server-side Fabric mod suite for Minecraft 1.21.11 and Java 21.
Install `rankquest-core` first, then add only the feature modules you want.

## Artifacts

The current source version is **1.1.0**. Each artifact has its own GitHub
Release and downloadable JAR:

| Artifact | Description | Release |
| --- | --- | --- |
| `rankquest-core` | Shared API, permissions, configuration, SQLite storage, and Point economy | [Core 1.1.0](https://github.com/obotkkkk/rankquest/releases/tag/rankquest-core-v1.1.0) |
| `rankquest-quest` | Daily and weekly quests | [Quest 1.1.0](https://github.com/obotkkkk/rankquest/releases/tag/rankquest-quest-v1.1.0) |
| `rankquest-rank` | Server ranks and tickets | [Rank 1.1.0](https://github.com/obotkkkk/rankquest/releases/tag/rankquest-rank-v1.1.0) |
| `rankquest-top` | Player statistics and leaderboards | [Top 1.1.0](https://github.com/obotkkkk/rankquest/releases/tag/rankquest-top-v1.1.0) |
| `rankquest-cosmetic` | Server-side cosmetics | [Cosmetic 1.1.0](https://github.com/obotkkkk/rankquest/releases/tag/rankquest-cosmetic-v1.1.0) |
| `rankquest-truyna` | Player bounty feature | [Truy Nã 1.1.0](https://github.com/obotkkkk/rankquest/releases/tag/rankquest-truyna-v1.1.0) |
| `rankquest-taixiu` | Point-based Tài Xỉu game with verifiable results and optional webhooks | [Tài Xỉu 1.1.0](https://github.com/obotkkkk/rankquest/releases/tag/rankquest-taixiu-v1.1.0) |

Download the JAR and README asset from each release. Put the core JAR and the
selected module JARs in the server's `mods/` directory. Feature modules require
RankQuest Core; the Tài Xỉu module requires core 1.1.0 or newer.

## Build from source

```sh
./gradlew build
```

Core source is in `core/`; optional feature projects are in `modules/`. Gradle
includes a feature project when its directory is present. See [CORE.md](CORE.md),
[SPEC.md](SPEC.md), and [TEST.md](TEST.md) for additional project documentation.
