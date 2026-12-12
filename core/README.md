# RankQuest Core 1.1.0

The required server-side foundation for RankQuest feature modules. Core
provides API version 2, permissions, configuration, SQLite-backed persistence,
and the Point economy.

## Install

Use Minecraft 1.21.11, Fabric Loader 0.20.1 or newer, Java 21 or newer, and
Fabric API. Place `rankquest-core-1.1.0.jar` in the server's `mods/` directory
before adding any RankQuest feature modules.

See the repository's [CORE.md](../CORE.md) for API details.

## Build

From the repository root, run `./gradlew :rankquest-core:build`.
