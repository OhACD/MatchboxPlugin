# Getting Started

## Install

1. Use a Paper 26.3 server running Java 25.
2. Download `Matchbox-<version>.jar` (not the `-javadoc.jar`) from [GitHub Releases](https://github.com/OhACD/MatchboxPlugin/releases/latest) or [Modrinth](https://modrinth.com/plugin/matchboxplugin). Place it in `plugins/` and start the server.
3. Install and load the [official M4tchb0x map](https://www.planetminecraft.com/project/m4tchb0x-maps/) or configure your own world using the [Map Maker Guide](MapMakers.md). The geometry bundled in the default configuration references a loaded world named `m4tchbox`. If your world has a different name, save its locations in-game instead.

**ProtocolLib is optional.** Without a compatible build, Hunter Vision uses particles and skins use direct profile updates instead of ProtocolLib packets. If using ProtocolLib, choose a build that supports your exact server version and check startup logs for load errors.

## Start a game

1. In the loaded arena world, an admin with `matchbox.admin` runs `/mb start arena` to create the waiting session and join it.
2. Other players run `/mb join arena`. The bundled config allows 2–7 players.
3. The admin runs `/mb begin arena` to start the first Swipe phase.

`/mb list` shows nonempty waiting and active sessions. During a game, use `/mb leave` to leave; to leave a waiting session, use `/mb leave arena`. Admins can stop the game and restore players with `/mb stop arena`.

During Voting, open your inventory and left-click or right-click a voting paper. Papers fill the hotbar first, then the rows above it from left to right. You receive one for each other living, online player.

## Configure and troubleshoot

- For a custom arena, stand in its world and use `/mb setup init`, `/mb setup setspawn`, and `/mb setup setseat <number>`. Set the eligible discussion seats and run `/mb setup validate` before playing. See the [map setup workflow](MapMakers.md#recommended-workflow).
- Set phase durations, player limits, and other server defaults in `plugins/Matchbox/config.yml`. See the [Configuration Guide](Configuration.md) for keys and where they apply.
- If setup reports missing locations, check that the worlds named in the stored locations are loaded. Save distinct spawns and discussion seats for the intended player count; check the configured `session.min-spawn-locations` separately.
- For a quick admin test, `/mb debugstart arena` bypasses the configured player minimum, but still needs a nonempty waiting session within the player maximum and sufficient valid spawns.

See the [Commands Reference](Commands.md) for the complete syntax. For help, use [Discord](https://discord.gg/BTDP3APfq8); for a bug report, include your Paper, Java, and Matchbox versions and steps to reproduce.
