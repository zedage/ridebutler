# Tests

[Index](README.md)

- `scripts/check.sh` runs everything.
- `core`: road networks are invented with `Net` (metres around a point in the sea). Every rule in
  [routing.md](routing.md) has a case: bridge, river, motorway exit, other carriageway, one way, round trip, out and back.
- `cli`: OSM rules, cutting ways, the OPL format.
- A bug starts with a failing test on an invented network. Real tracks are only for local comparison.
