<div align="center">
  <br />
  <img src="docs/YunosBossesLogo.png" alt="Yuno's Bosses" width="420" />

  <p>
    <img src="https://img.shields.io/badge/Java-21-orange?logo=openjdk&logoColor=white" alt="Java 21" />
    <img src="https://img.shields.io/badge/Minecraft-1.21.7-brightgreen" alt="Minecraft 1.21.7" />
    <img src="https://img.shields.io/badge/Loader-Fabric-blue" alt="Fabric" />
    <img src="https://img.shields.io/badge/License-MIT-lightgrey" alt="MIT License" />
  </p>

</div>

> A Minecraft mod adding difficult endgame boss encounters, built solo in Java over ~10 months.

## Engineering highlights

### Tech Stack

Java 21 · Gradle · JUnit 5 · GitHub Actions CI · Binary Networking · Codec Serialization

### Crash-resilient terrain snapshot & rollback

Boss Domains [DomainExpansion.java](src/main/java/com/yuno/yunosbosses/spell/implementation/misc/DomainExpansion.java) mutate shared terrain, so snapshots are persisted write-ahead before any mutation [DomainFloorPersistentState.java](src/main/java/com/yuno/yunosbosses/world/DomainFloorPersistentState.java). Records use palette deduplication and bit-packed coordinates to keep storage small, schema codecs stay backwards-compatible with legacy records, overlapping snapshots merge ownership handoffs, and startup performs LIFO crash recovery to restore terrain after an unclean shutdown. Covered by JUnit 5 tests [DomainFloorRecordTest](src/test/java/com/yuno/yunosbosses/world/DomainFloorRecordTest.java).

### Server-authoritative Domain Clash

A realtime conflict state machine running entirely server-side [DomainClashManager.java](src/main/java/com/yuno/yunosbosses/domain/clash/DomainClashManager.java): concurrent cooldown/burnout tracking, input rate-limiting to withstand packet floods, scoped broadcasts so only affected clients receive updates, and teardown on disconnect, death, and shutdown. Networking uses 20+ custom client-to-server and server-to-client payloads wired through a central registry [ModMessages.java](src/main/java/com/yuno/yunosbosses/network/ModMessages.java).

### Player components & spell/vow pipeline

Player state: spells, mana, transformation, and binding vows live in extensible components with codec-based persistence and throttled client sync [PlayerSpellComponent.java](src/main/java/com/yuno/yunosbosses/component/PlayerSpellComponent.java), [PlayerManaComponent.java](src/main/java/com/yuno/yunosbosses/component/PlayerManaComponent.java), [PlayerTransformationComponent.java](src/main/java/com/yuno/yunosbosses/component/PlayerTransformationComponent.java), [PlayerBindingVowComponent.java](src/main/java/com/yuno/yunosbosses/component/PlayerBindingVowComponent.java). All casts pass a centralized validation gate before execution [SpellCastHelper.java](src/main/java/com/yuno/yunosbosses/util/SpellCastHelper.java).

### Boss-AI framework

Bosses extend an abstract attack-goal and ability framework (Template Method / Strategy), sharing behaviour while defining their own attacks [AbstractBossAttackGoal.java](src/main/java/com/yuno/yunosbosses/entity/goal/AbstractBossAttackGoal.java). Contribution tracking aggregates concurrently and evicts stale entries to avoid memory leaks [BossContributionTracker.java](src/main/java/com/yuno/yunosbosses/util/BossContributionTracker.java).

## Features

### Bosses
* Ubel
* Methode
* Naoya
* Fern

### Spells
13 Unique Spells.

## Requirements & Installation

### Requirements
* **Minecraft:** 1.21.7 – 1.21.8
* **Java:** 21+
* **Fabric Loader:** `>= 0.18.4`
* **Required Dependencies:**
  * [Fabric API](https://modrinth.com/mod/fabric-api) (`>= 0.129.0`)
  * [GeckoLib](https://modrinth.com/mod/geckolib) (`>= 5.2.1`)
  * [Player Animation Library (PAL)](https://modrinth.com/mod/player-animation-library) (`>= 1.0.12`)
* **Recommended (Optional):**
  * [Bendable Cuboids](https://www.curseforge.com/minecraft/mc-mods/bendable-cuboids) — enables limb bending for player animations

> Cardinal Components API is bundled inside the mod JAR and does not need to be installed separately.

### Installation
1. Install [Fabric Loader](https://fabricmc.net/use/installer/) (`>= 0.18.4`) for Minecraft `1.21.7` or `1.21.8`.
2. Download the mod JAR from the [Releases](https://github.com/JunoPaakkanen/yunos-bosses/releases) page (or build it from source below) along with the required dependencies listed above.
3. Place all JAR files into your Minecraft `mods/` directory. For multiplayer, the mod must be installed on both the client and the server.
4. Launch Minecraft using the Fabric profile.

## Building from Source

### Prerequisites
* **JDK 21** (the Gradle Wrapper is included; no separate Gradle installation is required)
* **Git**

### Build
```bash
git clone https://github.com/JunoPaakkanen/yunos-bosses.git
cd yunos-bosses
./gradlew build
```
On Windows, use `gradlew.bat build` instead of `./gradlew build`.

The compiled mod JAR is output to `build/libs/yunosbosses-<version>.jar` (exclude the `-sources.jar` file when installing).

### Useful Gradle Tasks
* `./gradlew test` — Run the JUnit 5 test suite
* `./gradlew runClient` — Launch a development Minecraft client with the mod loaded
* `./gradlew runServer` — Launch a development Minecraft server
* `./gradlew runDatagen` — Regenerate data-generated assets and data in `src/main/generated`

## License
MIT
