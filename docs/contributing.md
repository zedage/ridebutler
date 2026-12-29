# Contributing

You only need Docker and Git.

```bash
git config core.hooksPath .githooks   # once: checks before every commit
scripts/check.sh                      # compile and test
./gradle.sh :core:test                # any Gradle task
./gradle.sh :app:assembleDebug        # app for tests
scripts/release.sh                    # signed app, creates a key outside of the repository on the first run
```

- Everything in this repository is in English. Only the texts of the app and of Google Play are
  translated. A new text needs all four languages: [specs/i18n.md](../specs/i18n.md).
- Work on a branch and open a pull request. Nobody pushes to `main`, only the owner merges.
- A new version is published by the merge: [release.md](release.md).
- Never commit GPX files, keys or map data. Tests use invented roads only.
- How the calculation works: [specs/routing.md](../specs/routing.md).
