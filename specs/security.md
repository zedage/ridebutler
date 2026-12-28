# Security and privacy

[Index](README.md)

- The repository is public. `.gitignore` and `.githooks/pre-commit` block GPX files, keys and map data.
- GPX files are untrusted: a DTD is refused, so no entity expansion and no outside files.
- The app uses the internet only in `Downloads.kt`: HTTPS, two fixed addresses at GitHub, nothing about the rider in a request. No other
  code may open a connection. MapLibre gets all its answers from `MapSource`. More than that only after asking.
- Loaded files count only if size and SHA-256 fit the index. File names from the index cannot contain a folder.
- The app never installs an app. A new version opens in the browser, and Android accepts only the same signing key.
- Backups are off, because tracks are private.
- The signing key is in `~/.config/ridebutler-signing`, never in the repository.
- Dependencies: as few as possible, fixed versions. New ones only after asking.
