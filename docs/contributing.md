# Contributing

You only need Docker and Git.

```bash
git config core.hooksPath .githooks   # once: checks before every commit
scripts/check.sh                      # compile and test
./gradle.sh :core:test                # any Gradle task
./gradle.sh :app:assembleDebug        # app for tests
scripts/release.sh                    # signed app, creates a key outside of the repository on the first run
scripts/publish.sh                    # only the owner: a new version on GitHub
```

- Everything in this repository is in English. The app can get more languages: [specs/i18n.md](../specs/i18n.md).
- Work on a branch and open a pull request. Nobody pushes to `main`, only the owner merges.
- Never commit GPX files, keys or map data. Tests use invented roads only.
- How the calculation works: [specs/routing.md](../specs/routing.md).
