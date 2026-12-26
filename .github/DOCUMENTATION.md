# Matchbox Documentation Guide

- [README](../README.md): project overview, installation entry point, and build command.
- [docs/](../docs/README.md): canonical guides for server owners, map makers, and contributors.
- [API quick start](../docs/API.md) and [API reference](../MatchboxAPI_Docs.md): integration examples and current behavior. Verify signatures against source and run `./gradlew javadoc` for public API changes. CI does not publish a Javadoc website.
- [Changelog](../CHANGELOG.md): notable user-facing changes under the current unreleased heading.
- [Wiki staging](../wiki-pages/README.md): navigation and summaries for the GitHub Wiki. Link to the canonical guides instead of copying commands, examples, or requirements into a second reference.

When behavior changes, update the affected guide and examples in the same change. Verify relative links, compare command and configuration examples with the implementation, and check Wiki summaries for statements affected by the change.
