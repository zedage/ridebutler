# Security and privacy

[Index](README.md)

- The repository is public. `.gitignore` and `.githooks/pre-commit` block GPX files, keys and map data.
- GPX files are untrusted: a DTD is refused, so no entity expansion and no outside files.
- The app sends nothing. No analytics, no crash reports.
- Dependencies: as few as possible, fixed versions. New ones only after asking.
