# Data package

[Index](README.md) · for people: [docs/map-data.md](../docs/map-data.md)

`data/build.sh REGION` reads `data/regions/REGION.conf` and writes `data/out/REGION`. Nothing of it is committed.

| File | Content |
|---|---|
| `roads.bin` | Road graph in tiles of 0.1 degrees |
| `places.tsv` | One place per line: category, OSM value, lat, lon, name, opening hours, phone, town (may be missing in old files) |
| `map.pmtiles` | Map up to zoom 14, cut from the daily Protomaps build |
| `region.properties` | `format=1`, `name`, `date` |

`data/map.sh REGION` adds the last two. `data/pack.sh REGION` packs all four, stored without compression, into `data/out/REGION.zip`, and
the places with `region.properties` into `REGION-places.zip`. The app accepts exactly these two sets of files; the small one only if
`name` is the one of the imported region.

Town: `addr:city`, otherwise the nearest `place=city|town|village` (`cli/Towns.kt`).
The same place mapped twice (same category and name within 60 m) is kept once.

## roads.bin, version 1

Big-endian header: magic `RCRD`, version, tile count, then per tile key (int), offset (long), length (int). Key:
`floor((lat+90)*10) * 3600 + floor((lon+180)*10)` of the first point of the edge. Tile body: Deflate, varints: edge count, then
per edge from, to, flags, point count, points as zigzag deltas in 1e-7 degrees. Flags: 1 forward, 2 backward, 4 no access
to places (motorway). Node numbers are unique in the file. Change the version with every change of the format.

## Rules for OSM tags (`cli/Osm.kt`)

- Access: the most specific of `motorcycle`, `motor_vehicle`, `vehicle`, `access` decides. Unknown values forbid.
- `track` and `pedestrian` only with an explicit permission for motor vehicles.
- Bollards and similar barriers cut the road. A gate cuts it only if tagged as closed to motorcycles.
- Networks below 10 km without connection are dropped.
- Fuel: no private stations, none only for trucks or boats, none with only gas, hydrogen or AdBlue.
