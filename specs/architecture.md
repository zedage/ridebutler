# Architecture

[Index](README.md)

| Part | Content |
|---|---|
| `core/` | Plain Kotlin/JVM 17 without Android classes: GPX, road graph, map matching, detour search, region files |
| `cli/` | `build` (region from OPL) and `list` (places for a GPX file) |
| `data/` | Download and filter of OpenStreetMap extracts, in Docker (`osmium`) |
| `app/` | Android app: Compose, MapLibre Native, `LocationManager` (no Google services) |
| `play/`, `scripts/play.py`, `release.yml` | Entry on Google Play, and the way of a version to Google Play and GitHub ([docs/release.md](../docs/release.md)) |
| `docker/`, `gradle.sh` | Build environment in a container, stays warm for an hour |

`RoutePlaces.compute(region, track)` is the entry point for the app and the CLI:

    GPX -> Track -> RegionPackage.readRoads (tiles around the track) -> MapMatcher -> DetourSearch -> ReachablePlace
                                                                                    position + corridor -> upcoming()

The calculation runs for a `Section` of the track, always with the largest corridor. Position, corridor and category only filter the
result. All route metres count from the start of the track.

`core` has no dependencies. Large structures are flat arrays, because the graph has to fit into the memory of a phone.

## App

- `AppModel`: all state. One job at a time (import, open, compute); failures become a text for people.
- **Look ahead** (`AppModel.loadAhead`): when the section gets too short for position, corridor and look ahead, the next one is loaded in
  a job of its own, so that buttons still work. Only `route` changes: camera, list, details and detour stay. A `Mutex` allows one road
  network at a time. Too little memory: a new setting is taken back, opening a tour tries the next smaller look ahead, and while
  riding the known places stay (next try after 10 km).
- `RoutePlaces.reachM` is how far the list is complete. Null means unknown and is shown as "measuring", never as "nothing ahead".
- **Around me** (`AppModel.around`): `core/Surroundings` keeps the roads around the rider. New distances every 100 m of riding, files are read
  again after 3 km. The list, the symbols and the map show these places, and `loadAhead` waits, so that only one road network is in the
  memory. Without a route there is nothing else to show, so every job (`launchWork`) that ends without one switches it on. A way without a
  route is not saved.
- `MapList`: countries to load, update and delete. The same in **Map files** and on the first screen without a map.
  Maps come only from `Downloads`, there is no way to open a file of the phone.
- `OpeningHours` (in `core`): a normal week from the tag of OpenStreetMap. Certain or null, never guessed: seasons, comments, school holidays and the like are
  null, then the details show the tag as it is. Unlike the specification, hours after midnight stay if the next day has hours of its own.
- `RegionStore` (in `core`): imports each zip into its own folder in `files/regions`, known file names only, replaces the same region when complete.
  A new folder name each time, because MapLibre caches by path.
- `Downloads`: the only code with internet. Small files at once, maps through the `DownloadManager` of Android, which goes on when the app is
  closed. `Updates`: what is offered (`core/Catalog`), running downloads (kept in the settings), and the check once a day and after an update of the app (without the version of the app if Google Play installed it).
  Loaded places wait in `files/waiting` and are imported at the next start, before anything is measured, never while a list is
  shown. Maps are only loaded on a tap and imported when the app is visible. Questions never appear above 5 km/h or with the rain lock.
- `MapSource`: all regions on the phone as one map source. An OkHttp interceptor answers the tile requests of MapLibre from the files (`MapTiles` in `core`), the first region with the tile wins. One source per region drew shared tiles up to seven times.
- `RouteMap`: MapLibre with the style from the assets (`data/style/generate.mjs`), glyphs and sprites from the assets.
- `MainActivity`: GPS while visible, screen stays on, rain lock.
- `RouteStore`: a copy of each open GPX file in `files/routes/ID`, with name and track number. The same track of a file with the same
  name replaces the old one. The active one is computed again at the start (a few seconds). `files/route.gpx` of older versions is
  taken over.
- Opening, changing and closing a route are urgent jobs (`launchWork`): they stop the measuring of an earlier route and wait for
  everything else. All other jobs are ignored while one runs. A route without a map file does not replace the one on the screen.

**Rain lock**: a layer on top consumes all touches, system bars are hidden, lock task mode (pinning) stops system gestures.
Android asks for the pinning every time; a "No" still leaves the touch layer. Unlock: volume up held for 1 s, measured on key repeats.
If the rider unlocks while Android still asks, the app would stay pinned: the next touch releases it (`releaseStrayPin`).

**Position**: `core/RouteProgress` searches near the last position first, then the whole track. Beside the route (60 m) the last position
is kept. The list moves in steps of 100 m.

**Drawn position** (`AppModel.shown`): only for the map, see [routing.md](routing.md). `location` is always the measured one, and all
distances use only that. `core/Tunnels` reads the tunnels ahead from the map tiles (40 km, again after 20 km), `core/TunnelRide`
guesses the position, once a second while the app is visible.

**Pin** (`AppModel.pin`): beside "On the route" and "Around me", which stay as they were below it. Measured once with `core/Surroundings`,
nothing is kept but the result. Changes `list`, never `next`. Removed by its cross, back, the position button, a switch in the list, a way
to a place, and another route. While riding on, the map follows again but the pin stays.

**Speed** (`AppModel.speedKmh`, `limitKmh`): from positions with a speed, gone after 3 s without one, so also in tunnels. `core/SpeedLimits`
keeps the roads within 3 km, read again after 2 km. Below 3 m/s the limit stays, because the direction is not known. Red above the
limit + 2 km/h. Upright with an open panel it moves from the upper right to below the menu.

**Follow** (`AppModel.follow`): starts when a route sees the position on it for the first time, and with the rain lock. Ends when the map
is moved by hand, and starts again after 20 s in motion without a touch (`followAgain`), or with the target button, which also
works before the first position. A chosen place pauses it until the place is closed.

**Detour** (`AppModel.ride`): one at a time, saved as place, exit and visited or not, planned again after a restart. A new track ends
it. The list keeps counting from where the route was left.

**Colours** (`ColorMode`): light, dark or like the phone, light by default. App, map style and system bars change together. A new style
must not move the camera.

**Position and following on the map**: `LocationComponent` of MapLibre, fed by the app (no location engine). 3D is `TRACKING_GPS` with tilt and
padding: the arrow is a fixed distance above the lower edge, upright just above the symbols, in landscape lower. Flat is `TRACKING_GPS_NORTH`. `AppModel.heading` comes from `core/Heading`: bearing of the GPS above 2 m/s, from
0.7 m/s if its error is below 30 degrees, else the way since the last point. It stays while standing. MapLibre also ends tracking when the app itself moves the camera: wrap such moves in `Zoomer.isApp`.

**Movement** (`drawRide` in `RouteMap`): `core/SmoothRide` gives the position for every picture, at most 60 a second, and MapLibre adds no
animation of its own (`trackingAnimationDurationMultiplier(0)`). The loop waits while nothing moves. One position a second animated by
MapLibre showed every new position as a kick.

**Symbols of the places**: two layers each. Symbols never hide each other away, the last one of the list is drawn first and fuel on top. The distances are placed
in the opposite order against the symbols, so that no distance of a covered place stands below the symbol of another one.

**Zoom** (`Zoomer`): one remembered value for 3D, one for flat. Only zooms by the rider count, not those of the app. While the map moves with
the rider it reports "idle" after every picture, so `Zoomer.follow` watches the fingers then, otherwise the idle listener. `core/AutoZoom`
replaces the value for 3D while it is on: 18.5 up to 30 km/h, one level less for twice the speed, 16.4 from 130 km/h. A spring without
swinging follows the speed, and up to 3 km/h up and down change nothing. What the rider adds with +, - or two fingers is saved on its own
(`autoShift`), so the zoom without auto zoom stays as it was. MapLibre drops a movement when a position comes in between: `Zoomer.follow`
checks that every movement of the app arrived, and finishes it. The last section of
the map is saved on pause and shown again after a restart; a new GPX file starts with the whole route.

**Booking.com**: search link with name and town, for hotels, guest houses, motels and hostels. There is no public way from a name to the page
of a hotel.

**Screen**: map in full size, `CategoryButton`s on it (bottom, or right side in landscape), each switches a category of `AppModel.categories`. A button of its own opens the list: a switch that
also opens something would be on by accident. List (`listOpen`) and details (`selected`) share
one panel below or beside the map; details win. Closing the details returns to the earlier view. A tap on the map takes the nearest place
of the shown categories within 30 dp.

**Google Maps**: `geo:` intent with name and town as search text and the position as centre, so that Google shows its details and not only a
pin. There is no way to a certain entry without the place ID of Google, so "Exact spot" shows a pin at the coordinates. No Google data inside
the app: it needs internet and a paid key.
