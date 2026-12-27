# Configuration Guide

Matchbox now separates server tuning from map geometry.

## Config Sources

### Global Server Config

Location: `plugins/Matchbox/config.yml`

Use this for server-level gameplay tuning:

- Phase durations
- Voting thresholds and penalties
- Cosmetic toggles
- Ability selection preferences
- Session player limits

### World-Local Map Config

Location: `<world-folder>/matchbox-map.yml`

Use this for map-specific data:

- Map metadata (`map.id`, `map.display-name`, `map.creator`)
- Seat locations
- Spawn locations
- Eligible discussion seat IDs

This is the preferred source for map packages and multi-map servers.

Precedence is per key: world-local spawn locations, seat locations, and eligible seat IDs each replace their global counterparts when present, without merging entries. A missing key falls back independently; an explicitly empty list can suppress fallback. On `/mb begin`, explicit session spawns and seat IDs take precedence. Matchbox chooses the target world from the session's discussion location, then its first spawn, then its first player.

## Global Config Fields

The examples below show commonly changed settings. See the [bundled config](../src/main/resources/config.yml) for all shipped keys and defaults.

### Session and Player Limits

```yaml
session:
  min-players: 2
  max-players: 7
  min-spawn-locations: 1
```

`session.max-players` controls both joining and starting a session. The maximum supported setting is 20; the default is 7.

### Phase Durations

```yaml
swipe:
  duration: 180

discussion:
  duration: 60

voting:
  duration: 30
```

### Voting Threshold and Penalty

```yaml
voting:
  threshold:
    at-20-players: 0.20
    at-7-players: 0.30
    at-3-players: 0.50
  penalty:
    per-phase: 0.0333
    max-phases: 3
    max-reduction: 0.10
```

### Abilities

```yaml
spark:
  secondary-ability: random  # random, hunter_vision, spark_swap, delusion

medic:
  secondary-ability: random  # random, healing_sight
```

### Cosmetics and Sign Mode

```yaml
cosmetics:
  use-steve-skins: true
  random-skins-enabled: false

sign-mode:
  enabled: true
```

## World-Local Map Config Example

Generate the metadata with `/mb setup init`; it records the installed plugin version. This minimal example uses one seat and one spawn to illustrate the format, not a full arena.

```yaml
map:
  id: creator_map
  display-name: Creator Map
  creator: MapMaker
  schema-version: 1
  plugin-version: '1.0.0'

discussion:
  seat-spawns: [1]
  seat-locations:
    1:
      world: creator-world
      x: 110.5
      y: 64.0
      z: 210.5
      yaw: 90.0
      pitch: 0.0

session:
  spawn-locations:
    - world: creator-world
      x: 100.5
      y: 64.0
      z: 200.5
      yaw: 0.0
      pitch: 0.0
```

## Editing Strategy

Recommended: use setup commands instead of manual file editing.

- `/mb setup init <map-id> [display name]`
- `/mb setup setspawn`
- `/mb setup setseat <seat-number>`
- `/mb setup seatspawns set ...`
- `/mb setup validate`

## Migration From Legacy Global Geometry

If you have old seat/spawn config in `plugins/Matchbox/config.yml`:

1. Enter the target map world.
2. Run `/mb setup importlegacy`.
3. Use `/mb setup importlegacy overwrite` to force replacement.
4. Validate with `/mb setup validate`.

Startup migration only scans already-loaded worlds that already have a map config. It can fill empty geometry from resolvable legacy data. Normal import preserves populated local sections; `overwrite` replaces geometry but does not rename the saved worlds.

## Troubleshooting

### Game starts with global fallback instead of map config

- Check whether `<world>/matchbox-map.yml` exists.
- Run `/mb setup info` in that world.
- Run `/mb setup validate` and fix reported issues.

### Import copied seats but not spawns

- Check that the worlds used by the legacy spawn locations are loaded.
- Re-save spawns in the target world if the legacy locations point elsewhere. Use `overwrite` only if you intend to replace existing world-local geometry.

### Missing worlds in saved locations

- Ensure location worlds are loaded on server start.
- Re-save locations in the correct target world.
