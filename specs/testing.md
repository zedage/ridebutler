# Tests

[Index](README.md)

- `scripts/check.sh` runs everything.
- GitHub runs the same script for every pull request and on `main` (`.github/workflows/checks.yml`). Only on the runners of GitHub, never
  on own machines: the repository is public, so a pull request can bring any code. The workflow has no secrets, may only read, and
  actions are fixed to a commit.
- `core`: road networks are invented with `Net` (metres around a point in the sea). Every rule in
  [routing.md](routing.md) has a case: bridge, river, motorway exit, other carriageway, one way, round trip, out and back.
- `data`: checks before publishing, cutting and index (`data/test_publish.py`).
- `cli`: OSM rules, cutting ways, the OPL format.
- `app`: checked by hand in an emulator (API 36), offline: import, GPX, simulated GPS, rain lock with the real key events, dark,
  landscape. Not yet automated, and not yet tested on a real phone.
- A bug starts with a failing test on an invented network. Real tracks are only for local comparison.

## Tunnels on real map data (2026-12-28)

Generated ways on the Swiss map: Gotthard 16,900 m (in reality 16.9 km), Gubrist 3,360 m, eight on the Axenstrasse, and Flims. In the
emulator with positions 5 m beside the line: GPS lost before the 1.6 km tunnel on the Axenstrasse, arrow at the end of it, distances
unchanged, then GPS again. Not yet tested in a real tunnel.

## Comparison with OSRM (2026-12-27)

OSRM 6.0.0 ran locally with the car profile and `weight_name = 'distance'`, on the same day of map data (Switzerland). 25 real
tracks and 4 generated tours (motorways, 911 km together), random sample of places, corridor 20 km, same exit for both.

- 2705 of 2787 detours are within 10 % or 300 m.
- 64 are shorter than OSRM. 44 of them agree once OSRM ignores turn restrictions, which we ignore too.
- The other cases checked by hand: roads closed by bollards, private gates or permits that OSRM uses, a legal road that OSRM
  avoids, and starts inside a roundabout. No error of the search was found; not every remaining case was checked.

Ways to places (`list --ways FILE` writes them as GPX): two generated tours in Austria and Slovakia, 1239 places, corridor 10 km. All
agree with the list within 100 m, one has no way back. Of 853 ways compared, 15 differ: the largest because OSRM uses a pedestrian
zone that needs a permit. The others were not all checked by hand.

## Sections against the whole route (2026-12-28)

Two generated tours (Alps 462 km, Rhine 416 km), look ahead 100 km, every 25 km, all corridors and categories: about 328,000 entries. Ten
differ, all of one place, by about 20 m on the route, because the matching starts at another track point. "Back" was not compared.

Time on a computer with 512 MB of memory and two cores, corridor 20 km: Alps 2.8 s on average (at most 3.6 s), Rhine 4.3 s (at most
6.8 s). The whole Rhine tour does not fit into 512 MB. Not yet measured on a phone.

## Around the rider (2026-12-28)

22 random positions on the two generated tours, up to 20 km: the distance in the list and the length of the drawn way agree for all 132
places compared. With 512 MB of memory on a computer: 1.2 to 1.4 s on average to load, at most 45 ms for new distances.

## Loading maps (2026-12-28)

In the emulator, from the real release: Slovakia and France (two parts), the files on the phone equal the built ones. Goes on after the
app was closed and after flight mode. Cancel, full storage, no connection and a damaged file leave the old map as it was. Questions with
a metered network. New places wait while a route is open. Packets of the app counted with `iptables`: none while riding, moving the map
and using the pin, and none with **Check for updates** switched off. The notice about a new version was tested with an invented number.
Not yet tested on a real phone.
