# Contributing

Thanks for considering contributing! A few quick guidelines:

- Use JDK 25 and the checked-in wrapper. For code changes, run `./gradlew check` (Windows: `gradlew.bat check`) to run tests and the coverage gate. Run `./gradlew assemble` to verify packaging when build inputs change.
- Follow existing coding conventions and write tests for behavior changes.
- Open a PR against `main` with a clear description and changelog entry for non-trivial changes.

[CI](../.github/workflows/ci.yml) compares session creation performance on pull requests against the PR base commit and on pushes to `main`, `master`, and `dev` against the previous branch tip. The comparison skips tag pushes, new branches without a previous tip, and baselines without usable timings.

If you plan bigger changes, open an issue first to discuss design and scope. For questions, join the Discord.
