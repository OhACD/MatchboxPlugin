# Matchbox API Reference

Start with the [integration quick start](docs/API.md). For method signatures, nullability, and annotations, generate Javadoc with `./gradlew javadoc` (output: `build/docs/javadoc/`) or download the matching Javadoc JAR from [GitHub Releases](https://github.com/OhACD/MatchboxPlugin/releases).

## Sessions and lifecycle

| API | Use |
| --- | --- |
| `MatchboxAPI.createSessionBuilder(name)` | Supply online players and explicit spawns. `startWithResult()` returns either an `ApiGameSession` or a typed error; `start()` returns just the optional session. |
| `MatchboxAPI.getSession(name)`, `getAllSessions()`, `getPlayerSession(player)` | Find live session handles. Do not retain a handle as proof that a session is still active. |
| `ApiGameSession` | Read phase, round, participants, alive status, and roles. Use `getPhaseController()` to inspect or request transitions, and check the returned boolean from transition methods. |
| `MatchboxAPI.endSession(name)` | End a named session. Prefer it over `endAllSessions()` in integrations that share the server with other sessions. |
| `SessionBuilder.createSessionOnly()` | Experimental: create a configured session without starting the game. |

`GameConfig` and `SessionBuilder.withCustomConfig(...)` exist, but the current startup paths do not apply those per-session settings. Configure timings, ability selection, and skins through the [server configuration](docs/Configuration.md).

## Threading and snapshots

- Create, query, and mutate live sessions and register or remove chat processors on Paper's primary thread. Live methods reject off-thread use.
- If a scheduled task changes a phase, re-check that the original session and intended phase are still current when it runs. Do not block or sleep on the server thread while waiting for a transition.
- Capture `GameSessionLog` or `GameStatistics` on the primary thread with `MatchboxAPI.getSessionLog(name)` or `MatchboxAPI.getSessionStatistics(name)`, or through the session handle. Process the returned snapshots without making live Bukkit calls. For per-player statistics off-thread, use `getStats(UUID)` with an ID captured on the primary thread.

## Extension hooks

### Events

Register and remove `MatchboxEventListener` instances with `MatchboxAPI.addEventListener(...)` and `removeEventListener(...)`. Event classes are available in `com.ohacd.matchbox.api.events`, but not all types are emitted by gameplay. Gameplay currently emits only `PlayerLeaveEvent`, once per departure: `VOLUNTARY` for `/mb leave`, `DISCONNECTED` for disconnects, `KICKED` for `ApiGameSession.removePlayer`, and `OTHER` when a player is moved out of an older game. `ApiGameSession.removePlayer` returns `false` if the player is not in that session; do not rely on start, end, elimination, or other event classes as lifecycle callbacks.

### Chat processors (experimental)

Register a `ChatProcessor` with `MatchboxAPI.registerChatProcessor(name, processor)` on the primary thread. This can be done before the named session starts. Keep the same processor instance if you need to unregister it. Matchbox discards its per-session routing state when the session is cleaned up.

Processors are called on the async chat path in registration order, before default routing. They can accept, modify, deny, or cancel a message using `ChatProcessor.ChatProcessingResult`. Do not call live Matchbox or Bukkit methods from the callback. This hook sees messages that reach the pipeline, not all chat; for example, alive-player Swipe chat is blocked before the pipeline.

Incoming messages initially use `GAME` regardless of sender state, so use `isAlivePlayer()` to distinguish players from spectators in a processor. Default routing sends alive-player chat to participants and `/mb spectate` watchers in that session. Spectator chat is visible only to the session's eliminated participants and watchers. A processor can opt out with `GLOBAL`, which leaves the original Paper event on the normal chat path.

The default `formattedMessage()` already includes a gray `[Spectator]` prefix for spectators. Processors can preserve it by appending the default component or replace the formatting entirely.

```java
import com.ohacd.matchbox.api.ChatProcessor;
import com.ohacd.matchbox.api.ChatProcessor.ChatProcessingResult;
import com.ohacd.matchbox.api.MatchboxAPI;
import net.kyori.adventure.text.Component;

class ArenaChat {
    private final ChatProcessor labelArenaMessages = message -> {
        Component prefixed = Component.text("[Arena] ").append(message.formattedMessage());
        return ChatProcessingResult.allowModified(message.withFormattedMessage(prefixed));
    };

    boolean register(String session) {
        return MatchboxAPI.registerChatProcessor(session, labelArenaMessages);
    }

    boolean unregister(String session) {
        return MatchboxAPI.unregisterChatProcessor(session, labelArenaMessages);
    }
}
```

### Role and ability hooks (experimental)

Use `SessionBuilder.withRoleAssignmentStrategy(...)` for custom role assignment and `withAbilityHandlers(...)` for session-scoped ability callbacks. `SessionAbilityContext` supplies the actor, optional target, role, phase, round, and alive status for the routed event. See the Javadoc and [session ability integration test](src/test/java/com/ohacd/matchbox/api/SessionAbilityIntegrationTest.java) for usage.

Do not treat `@Internal` methods or classes as integration contracts. `@Experimental` APIs can change between versions.
