# Security and privacy

[Index](README.md)

- The repository is public. `.gitignore` and `.githooks/pre-commit` block GPX files, keys and map data.
- GPX files are untrusted: a DTD is refused, so no entity expansion and no outside files.
- The app has no INTERNET permission: the manifest removes the one MapLibre asks for. Never add it without asking.
- Backups are off, because tracks are private.
- The signing key is in `~/.config/routecompanion-signing`, never in the repository.
- Dependencies: as few as possible, fixed versions. New ones only after asking.
