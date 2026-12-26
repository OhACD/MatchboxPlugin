# Developer Notes

Use the [contribution guide](https://github.com/OhACD/MatchboxPlugin/blob/master/docs/Contributing.md) for build and test commands and the [development policy](https://github.com/OhACD/MatchboxPlugin/blob/master/DEVELOPMENT_POLICY.md) for scope and compatibility expectations.

Matchbox's main package is `com.ohacd.matchbox`. `Matchbox` wires services and listeners, `SessionManager` tracks sessions, and `GameManager` coordinates active games through `SessionGameContext`. Tests live under `src/test/java`. Integrations should start with the [API guide](API).
