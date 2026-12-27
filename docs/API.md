# Matchbox API Quick Start

Use the API to create sessions, inspect live gameplay, or read logs and statistics from another Paper plugin. See the [API reference](../MatchboxAPI_Docs.md) for lifecycle and extension details.

## Add the dependency

Download the Matchbox plugin JAR from [GitHub Releases](https://github.com/OhACD/MatchboxPlugin/releases) and compile against that JAR, alongside Paper API. For example, put the JAR in your integration project's `libs/` directory:

```groovy
dependencies {
    compileOnly files('libs/Matchbox-1.0.0.jar') // Match the version installed on the server
}
```

Don't shade Matchbox into your plugin. Install it separately on the server and, for an integration that requires it, declare `depend: [Matchbox]` in your plugin's `plugin.yml`.

## Start and end a session

Call live Matchbox APIs on Paper's primary server thread. If the caller is asynchronous, schedule the live work with `Bukkit.getScheduler().runTask(...)`. Never call live APIs directly from a chat processor.

```java
import com.ohacd.matchbox.api.ApiGameSession;
import com.ohacd.matchbox.api.MatchboxAPI;
import com.ohacd.matchbox.api.SessionCreationResult;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;
import java.util.Optional;

class ArenaIntegration {
    static Optional<ApiGameSession> startArena(
            JavaPlugin plugin, String name, List<Player> players, List<Location> spawns) {
        SessionCreationResult result = MatchboxAPI.createSessionBuilder(name)
                .withPlayers(players)
                .withSpawnPoints(spawns)
                .startWithResult();
        if (result.isFailure()) {
            plugin.getLogger().warning("Cannot start " + name + ": "
                    + result.getErrorMessage().orElse("no error details"));
        }
        return result.getSession();
    }

    static boolean stopArena(String name) {
        return MatchboxAPI.endSession(name);
    }
}
```

Pass online players and explicit spawn locations in a loaded world; the builder does not load map spawns for you. Use a unique session name for each arena. Optionally supply discussion and seat locations with `withDiscussionLocation(...)` and `withSeatLocations(...)`. Shorter code can call `start()` when it only needs an `Optional<ApiGameSession>`.

Track the sessions your plugin owns, and end only those when cleaning up your integration. See the [API reference](../MatchboxAPI_Docs.md) before using experimental hooks.
