# Architecture

[Index](README.md)

| Part | Content |
|---|---|
| `core/` | Plain Kotlin/JVM 17 without Android classes: GPX, road graph, map matching, detour search, region files |
| `cli/` | `build` (region from OPL) and `list` (places for a GPX file) |
| `data/` | Download and filter of OpenStreetMap extracts, in Docker (`osmium`) |
| `app/` | Planned: Android app, Compose, MapLibre Native, `LocationManager` |

`RoutePlaces.compute(region, track)` is the entry point for the app and the CLI:

    GPX -> Track -> RegionPackage.readRoads (tiles around the track) -> MapMatcher -> DetourSearch -> ReachablePlace
                                                                                    position + corridor -> upcoming()

The calculation runs once per track with the largest corridor. Position, corridor and category only filter the result.

`core` has no dependencies. Large structures are flat arrays, because the graph has to fit into the memory of a phone.
