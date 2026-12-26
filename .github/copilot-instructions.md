# Matchbox repository instructions

Matchbox is a Java 25 plugin for Paper 26.3. It runs multiple independent social-deduction sessions through Swipe, Discussion, and Voting. Use the checked-in Gradle wrapper; [build.gradle](../build.gradle) is the source of truth for build versions and dependencies.

## What to preserve

- Follow the [development policy](../DEVELOPMENT_POLICY.md): prefer targeted fixes and incremental features over broad refactors. Preserve existing commands, configs, map setups, and public API contracts. Call out intentional behavior changes and any required migration.
- Production code lives under `src/main/java/com/ohacd/matchbox`; tests mirror it under `src/test/java`. `Matchbox` wires services and listeners, `SessionManager` tracks sessions, and `GameManager` coordinates active games through `SessionGameContext`. Keep new logic with the relevant phase, ability, chat, vote, or lifecycle component. Use `GameSessionQuery` for read-only listeners and `GameActionPort` when actions are needed rather than depending on all of `GameManager`.
- Scope game state, effects, and recipients to the correct session and world. Check delayed work against the current session, phase, and player state. When touching teardown, ensure listeners see the ended phase and timers are cancelled before restoring players; clean up session-scoped handlers and effects.
- Keep live API access and Bukkit world/player mutations on Paper's primary thread. Reuse the API thread guards and scheduler patterns; async chat code must not call live API methods directly. Keep ProtocolLib optional at startup and preserve the existing fallbacks when it is unavailable.
- `/matchbox` is built in `MatchboxCommand.createCommand()` and registered in `Matchbox.onEnable()` through `LifecycleEvents.COMMANDS`, not `plugin.yml`. Preserve `/mb` and `/mbox`, use typed Brigadier arguments and suggestions, and gate admin branches with `matchbox.admin`.
- Keep map geometry and metadata in `<world>/matchbox-map.yml` and server-wide settings/defaults in `src/main/resources/config.yml`. Preserve world-local precedence and legacy fallback/migration behavior in `ConfigManager`; see the [map maker guide](../docs/MapMakers.md).

## Tests and checks

- Add focused JUnit 5 regression or feature tests using the existing Mockito and AssertJ patterns. Test the actual Brigadier tree with `CommandDispatcher` for command behavior, including permissions and invalid inputs when relevant.
- Iterate with `./gradlew test --tests '*YourTest'`. For code changes, run `./gradlew check` before reporting completion. Inspect the results, not just the command invocation. `check` runs tests (including integration and stress tests) and enforces the JaCoCo coverage gate; do not lower the gate to make a change pass.
- Follow [CI](workflows/ci.yml) for build or workflow changes: `./gradlew clean check jacocoTestReport --warning-mode all --info`, then `./gradlew assemble`. CI verifies the JAR's expanded descriptor version and main class, and compares session creation performance against the PR base or previous branch tip when applicable.
- Mocked tests do not verify real Paper behavior. For changes involving client UI, packets, world interaction, timing, or lifecycle, identify what needs a Paper smoke test. Follow the [production readiness checklist](../docs/ProductionReadiness.md) before calling a release production ready.

## Docs and delivery

- Add notable changes under the current unreleased section of [CHANGELOG.md](../CHANGELOG.md). Update [commands](../docs/Commands.md), [configuration](../docs/Configuration.md), or [map maker docs](../docs/MapMakers.md) when the corresponding behavior changes. For public API changes, update Javadoc and [the API reference](../MatchboxAPI_Docs.md); update the [quick start](../docs/API.md) if affected. Verify public Javadoc with `./gradlew javadoc`.
- Check examples against the actual entry points and tests, particularly for experimental APIs. Follow the [documentation guide](DOCUMENTATION.md) when updating canonical guides and wiki summaries.
- Follow [contribution guidance](../docs/Contributing.md): describe changes and test evidence in PRs against `main`, and discuss larger changes first. Do not bump versions, tag releases, or publish as part of routine implementation. Release tags must match the Gradle version.
- Keep local IDE settings, Obsidian notes, Gradle/build output, and server run directories out of commits per [.gitignore](../.gitignore).
