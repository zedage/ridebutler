# Workflow

[Index](README.md) · for people: [docs/contributing.md](../docs/contributing.md)

- Everything in the repository is in English, except the translations ([i18n.md](i18n.md)). Talk to the operator in German, Swiss spelling.
- Work only on branches, never on `main`. Every change comes as a pull request. Only the operator merges, agents never do. A ruleset on
  GitHub refuses direct pushes, force pushes and deleting `main`, for everybody. Conventional Commits.
- A merge with a new `versionName` publishes it by itself (Google Play and GitHub), see [docs/release.md](../docs/release.md). So raise the
  version only for a change of the app, together with `versionCode` and `play/whatsnew/` in all languages.
- Never without asking: publishing, new dependencies, external services, weaker checks.

Done means: `scripts/check.sh` passes, new logic has tests, docs and specs are up to date, decisions are in
[decisions.md](decisions.md).
