# Data package

[Index](README.md) · for people: [docs/map-data.md](../docs/map-data.md)

`data/build.sh REGION` reads `data/regions/REGION.conf` and writes `data/out/REGION`. Nothing of it is committed.

| File | Content |
|---|---|
| `roads.bin` | Road graph in tiles of 0.1 degrees |
| `places.tsv` | One place per line: category, OSM value, lat, lon, name, opening hours, phone, town, cuisine (up to three values, `;` between them, only food), stars (1 to 5, only sleep). The last three may be missing in old files, older apps ignore them. Groceries (`SHOP`) come first, see below |
| `speeds.bin` | Speed limits of the roads (missing in regions before app version 0.10) |
| `map.pmtiles` | Map up to zoom 14, cut from the daily Protomaps build |
| `region.properties` | `format=2`, `id` (file name of the region), `name`, `date` (map), `places` (places, missing before app version 0.12: then `date`) |

`data/map.sh REGION` adds the last two. `data/pack.sh REGION` packs:

- all five, stored without compression, into `data/out/REGION.zip`
- `region.properties` and `places.tsv` into `REGION-places.zip`

With `small` as the second argument it makes only the small one. The app accepts exactly these sets of files, the full one also without
`speeds.bin`, and the one with only the places if `id` is an imported region. It still reads a file with only `region.properties` and
`speeds.bin`, nothing makes one any more. A full import replaces the region, also its speed limits. Inside the
zip the map is cut into entries `map.pmtiles.00`, `.01`, ... of 1 GB, so that no entry needs ZIP64.

Importing `REGION-places.zip` keeps the `date` of the map on the phone and only sets `places`.

With `BBOX` in the conf file a region is a box, otherwise the border of its sources at Geofabrik. Neighbours overlap at the border; the
app takes the same road and the same place once.

Town: `addr:city`, otherwise the nearest `place=city|town|village` (`cli/Towns.kt`).
The same place mapped twice (same category and name within 60 m) is kept once.

**Groceries and older apps**: versions before 0.17 stop at a category they do not know. But they first skip every line that is far away. So lines
with `SHOP` have the North Pole (`90`, `0`) as lat and lon, and the real position in two more columns at the end. Do not put a new category at
its real position before no phone has 0.16 any more. From 0.17 on the app skips unknown categories. If the first line is not `SHOP`, the file is
from before there were groceries, and the app says so instead of showing an empty list (`RegionPackage.isWithoutShops`).

## roads.bin, version 2

Big-endian header: magic `RCRD`, version, tile count, then per tile key (int), offset (long), length (int). Key:
`floor((lat+90)*10) * 3600 + floor((lon+180)*10)` of the first point of the edge. Tile body: Deflate, varints: edge count, then
per edge (sorted by from) from as zigzag delta to the previous edge, to as zigzag delta to from, flags, point count, points as zigzag
deltas in 1e-7 degrees. Flags: 1 forward, 2 backward, 4 no access to places (motorway). Change the version with every change of the format.

Node numbers are the ones of OpenStreetMap: this alone joins the networks of several regions, also from different days. A node with a
barrier gets a negative number per way that ends there, calculated from the number of the way, so it is the same in each region.

## speeds.bin, version 1

The same container as `roads.bin` with the magic `RCSP`, and the same tiles. Per known road (sorted by from): from and to as in
`roads.bin`, limit forward and backward in km/h, 0 if not known. A road is found by its two junctions, so the file also fits to a `roads.bin` of
another day. Two roads between the same junctions with different limits are left out. `OFFLINE=1 data/build.sh REGION` uses
the sources of the last run without a download.

## Publishing

`data/publish.sh places|maps` builds, `data/publish.py` checks and uploads to the one release `data` of `zedage/ridebutler-maps`. A
repository of its own, so that the key for uploading cannot change the code or the app.

- `index.tsv`: first line `ridebutler-index<TAB>1`, then per file: kind (`maps` or `places`), region, name, date, file, bytes, SHA-256, counts.
  The app ignores other kinds and further columns; any other change needs a new number in the first line.
- Packages above 1900 MiB are cut, because GitHub takes less than 2 GiB per file. The rows of a package are in the order of its parts.
- File names contain the checksum, so a name never gets another content. The index goes last. Files of the index before stay until the
  next run, for downloads that are running.
- Not published: damaged or incomplete files, an older date, or less than 90 % of the last time in any count (fuel, food, groceries and sleep each,
  size of roads, limits and map). `FORCE=1` skips only the last one.
- Sources are updated with the daily changes (`pyosmium-up-to-date`), for maps loaded completely again. Compared for Slovakia on
  2026-12-28: all 42 million objects equal, 1503 more just outside the border.

## Rules for OSM tags (`cli/Osm.kt`)

- Access: the most specific of `motorcycle`, `motor_vehicle`, `vehicle`, `access` decides. Unknown values forbid.
- `track` and `pedestrian` only with an explicit permission for motor vehicles.
- Bollards and similar barriers cut the road. A gate cuts it only if tagged as closed to motorcycles.
- Networks below 10 km without connection are dropped.
- Groceries: `shop` = supermarket, convenience or bakery. A fuel station with such a tag is in both categories.
- Fuel: no private stations, none only for trucks or boats, none with only gas, hydrogen or AdBlue.
- Speed limit: `maxspeed:motorcycle`, then `maxspeed`, each first with `:forward` or `:backward`. Numbers from 5 to 140, and kinds such as
  `CH:rural`. Not known: `signals`, `none`, several values, changing signs (`maxspeed:variable`), and `FR:rural` (80 or 90).
