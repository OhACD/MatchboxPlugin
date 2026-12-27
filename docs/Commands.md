# Commands Reference

This page covers all Matchbox commands.

## Command Aliases

All commands can be used as:

- `/matchbox`
- `/mb`
- `/mbox`

## Player Commands

### `/matchbox join <session>`
Join a waiting session. Games that have already started are not joinable.

### `/matchbox spectate <session>`
Teleport to a running session's arena spawn as a hidden spectator. You don't take up a player slot, get a role, or vote. Leave any game or waiting session before spectating.

Spectators, including eliminated players, are in adventure mode with flight. Other players can't see them, and they can't take damage, interact with blocks or players, or pick up items. Right-click the compass in the last hotbar slot to teleport to a live player in the session.

By default, spectators can read game chat from the session they watch. Their own messages have a gray `[Spectator]` prefix and go only to spectators in that same session, including eliminated players, not to living players or server chat.

### `/matchbox leave [session]`
Leave your active game, even if you've been eliminated. If the game is still running, you can then use `/mb spectate <session>` to return as a watcher. To leave a waiting session, supply its name.
Use `/mb leave` to stop spectating and return to your previous location and game mode. This also happens when the game ends or you disconnect.
Disconnecting removes you from the game and restores your inventory, location, and game mode right away. If the game is still running when you reconnect, you rejoin it as a watcher; use `/mb leave` to return.
Disconnecting also removes you from any waiting sessions you joined. Waiting sessions are removed when their last player leaves.

### `/matchbox list`
List nonempty waiting and active sessions.

### `/matchbox nick [name|random|reset]`
Manage your own nickname. In Discussion and Voting, other players see your active nickname above your head instead of your Minecraft username. Non-admins cannot change or reset a nickname during an active game.

## Admin Commands

### Session Management

- `/matchbox start <session>`: Create a waiting session, join it, and announce how to join it server-wide.
- `/matchbox begin <session>`: Start a waiting session that meets the player and spawn requirements. The server announces the session name and player count once; phase notices go only to players in the session who are playing that phase.
- `/matchbox stop <session>`: End and remove a session, including normal cleanup for an active game.
- `/matchbox remove <session>`: Remove the session record without the normal active-game teardown. Use `stop` for active games.

### Setup Tools (Recommended)

Run setup tools as an admin in the target world.

#### Metadata and Validation

- `/mb setup help`
- `/mb setup init [<map-id> [display name]]` (defaults to the current world and records the executing player as creator)
- `/mb setup info`
- `/mb setup validate`
- `/mb setup importlegacy [overwrite]`

#### Spawn and Seat Locations

- `/mb setup setspawn`
- `/mb setup setseat <seat-number>`
- `/mb setup listspawns`
- `/mb setup listseats`
- `/mb setup removespawn <index>`
- `/mb setup removeseat <seat-number>`
- `/mb setup clearspawns [confirm]`
- `/mb setup clearseats [confirm]`

Run `clearspawns` or `clearseats` without arguments first, then repeat with `confirm` in the same world.

#### Eligible Discussion Seats

- `/mb setup listseatspawns`
- `/mb setup seatspawns list`
- `/mb setup seatspawns add <seat-number>`
- `/mb setup seatspawns remove <seat-number>`
- `/mb setup seatspawns set <comma-separated-seats>`

### Other Admin Commands

- `/matchbox setdiscussion <session>`: Set session discussion location
- `/matchbox skip [session]`: Skip the current phase of a running session. Admins can target any running session by name, regardless of which game they're in. Without a name, the command targets the player's own game. The server console must supply a session name.
- `/matchbox cleanup`: Emergency nametag restore
- `/matchbox nick <player> <nick>`, `/matchbox nick random <player>`, and `/matchbox nick reset <player>`: Manage another player's nickname.

### Debug Commands

- `/matchbox debug`: Print server-wide session debug state.
- `/matchbox debugstart <session>`: Start for testing without enforcing the usual player minimum. The session still needs at least one player, cannot exceed the maximum, and must meet spawn requirements.
- `/mb debug eliminate <player> [defer-win]` (`matchbox.admin`): Eliminate an online player by Minecraft account name and make them a hidden spectator. Without `defer-win`, the game may end immediately. With it, Matchbox checks for a winner after resolving votes at the end of this round's voting phase.

## Permissions

`matchbox.admin` grants admin, setup, and debug command access. Ordinary player commands do not require a separate Matchbox permission.

## Common Workflows

### Create a New Drop-and-Play Map Package

1. Join the map world.
2. Run `/mb setup init <map-id> [display name]`.
3. Add spawns with `/mb setup setspawn`.
4. Add seats with `/mb setup setseat <number>`.
5. Set eligible seats with `/mb setup seatspawns set ...`.
6. Run `/mb setup validate`.
7. Ship the world folder with `matchbox-map.yml`.

### Migrate Existing Legacy Config into World-Local

1. Enter target world.
2. Run `/mb setup importlegacy`.
3. If needed, force replace with `/mb setup importlegacy overwrite`.
4. Verify with `/mb setup validate` and `/mb setup info`.

## Notes

- Map geometry editing is provided through `/mb setup ...` subcommands.
- Most location edits apply immediately.
- Commands use Minecraft's built-in command system, so the chat bar suggests subcommands, session names and confirmation options, and highlights invalid input in red before you press Enter.
- Individual seat numbers and spawn indexes are Brigadier integers of 1 or more. The comma-separated list passed to `seatspawns set` is validated on submission.
- Admin branches such as `setup` and `debug` are hidden without `matchbox.admin`. Some targeted nickname forms check permissions when submitted.
