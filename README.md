# Matchbox

Matchbox is a social-deduction minigame for Minecraft servers running **Paper 26.3** on **Java 25**.

Each round moves through **Swipe**, **Discussion**, and **Voting**. The Spark secretly infects players, the Medic tries to cure them, and the survivors vote to find the Spark.

- Run multiple independent games on one server.
- Configure phase timers, voting thresholds, abilities, and chat.
- Package custom arenas with a world-local `matchbox-map.yml`.

## Get started

1. Download the plugin from [GitHub Releases](https://github.com/OhACD/MatchboxPlugin/releases/latest) or [Modrinth](https://modrinth.com/plugin/matchboxplugin). Put the plugin JAR (not the Javadoc JAR) in `plugins/` and start the server.
2. Load the [official map](https://www.planetminecraft.com/project/m4tchb0x-maps/) or [set up your own arena](docs/MapMakers.md). ProtocolLib is optional; see the [installation guide](docs/GettingStarted.md) for what changes without it.
3. An admin runs `/mb start arena`, other players run `/mb join arena`, then the admin runs `/mb begin arena`. The default session size is 2–7 players.

## Documentation

[Commands](docs/Commands.md) · [Configuration](docs/Configuration.md) · [Map making](docs/MapMakers.md) · [Plugin API](docs/API.md) · [Changelog](CHANGELOG.md)

## Build and contribute

With JDK 25, run `./gradlew check assemble` from the repository root (`gradlew.bat check assemble` on Windows). The plugin JAR is written to `build/libs/`. See the [contribution guide](docs/Contributing.md) before opening a PR.

Get help on [Discord](https://discord.gg/BTDP3APfq8) or report bugs on [GitHub Issues](https://github.com/OhACD/MatchboxPlugin/issues).
