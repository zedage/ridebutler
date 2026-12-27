# Architecture

[Index](README.md)

| Part | Content |
|---|---|
| `core/` | Plain Kotlin/JVM 17 without Android classes: GPX, road graph, map matching, detour search, region files |
| `cli/` | `build` (region from OPL) and `list` (places for a GPX file) |
| `data/` | Download and filter of OpenStreetMap extracts, in Docker (`osmium`) |
| `app/` | Android app: Compose, MapLibre Native, `LocationManager` (no Google services) |
| `docker/`, `gradle.sh` | Build environment in a container, stays warm for an hour |

`RoutePlaces.compute(region, track)` is the entry point for the app and the CLI:

    GPX -> Track -> RegionPackage.readRoads (tiles around the track) -> MapMatcher -> DetourSearch -> ReachablePlace
                                                                                    position + corridor -> upcoming()

The calculation runs once per track with the largest corridor. Position, corridor and category only filter the result.

`core` has no dependencies. Large structures are flat arrays, because the graph has to fit into the memory of a phone.

## App

- `AppModel`: all state. One job at a time (import, open, compute); failures become a text for people.
- `RegionStore`: imports the zip into `files/region`, known file names only, replaces the old one when complete.
- `RouteMap`: MapLibre with the style from the assets (`data/style/generate.mjs`), glyphs and sprites from the assets.
- `MainActivity`: GPS while visible, screen stays on, rain lock.
- The last GPX file is kept as `files/route.gpx` and computed again at the start (a few seconds).

**Rain lock**: a layer on top consumes all touches, system bars are hidden, lock task mode (pinning) stops system gestures.
Android asks for the pinning every time; a "No" still leaves the touch layer. Unlock: volume up held for 1 s, measured on key repeats.
If the rider unlocks while Android still asks, the app would stay pinned: the next touch releases it (`releaseStrayPin`).

**Position**: `core/RouteProgress` searches near the last position first, then the whole track. Beside the route (60 m) the last position
is kept. The list moves in steps of 100 m.

**Follow** (`AppModel.follow`): starts when a route sees the position on it for the first time, and with the rain lock. Ends when the map
is moved by hand. A chosen place pauses it until the place is closed.

**Colours** (`ColorMode`): light, dark or like the phone, light by default. App, map style and system bars change together. A new style
must not move the camera.

**Screen**: map in full size, `CategoryButton`s on it (bottom, or right side in landscape). List (`listOpen`) and details (`selected`) share
one panel below or beside the map; details win. Closing the details returns to the earlier view. A tap on the map takes the nearest place
of the shown category within 30 dp.

**Google Maps**: `geo:` intent with the name as search text, so that Google shows its details and not only a pin. No Google data inside
the app: it needs internet and a paid key.
