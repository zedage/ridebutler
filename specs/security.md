# Security and privacy

[Index](README.md)

- The repository is public. `.gitignore` and `.githooks/pre-commit` block GPX files, keys and map data.
- GPX files are untrusted: a DTD is refused, so no entity expansion and no outside files.
- The app uses the internet only in `Downloads.kt`: HTTPS, two fixed addresses at GitHub, nothing about the rider in a request. No other
  code may open a connection. MapLibre gets all its answers from `MapSource`. More than that only after asking.
- Loaded files count only if size and SHA-256 fit the index. File names from the index cannot contain a folder.
- The app never installs an app. A new version from GitHub opens in the browser, and Android accepts only the same signing key.
- Backups are off, because tracks are private.
- Installed by Google Play, the app does not ask GitHub for a newer version: Google allows updates only through Google Play.
- The signing key is in `~/.config/ridebutler-signing`, never in the repository or on GitHub. Google has a copy, given by the operator.
- `release.yml`: the job that runs Gradle and libraries has no secrets. Only the second job has them, in the environment `play` that is open
  only for `main`: the upload key (Google can replace it) and access to Google Play through workload identity federation, tied to the ID of
  this repository, `main` and the environment. There is no lasting key for Google. Actions are fixed to a commit.
- The APK for GitHub comes from Google and must carry the certificate in `play/signer.txt`, otherwise it is not published.
- Dependencies: as few as possible, fixed versions. New ones only after asking.
