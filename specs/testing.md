# Tests

[Index](README.md)

- `scripts/check.sh` runs everything.
- GitHub runs the same script for every pull request and on `main` (`.github/workflows/checks.yml`). Only on the runners of GitHub, never
  on own machines: the repository is public, so a pull request can bring any code. The workflow has no secrets, may only read, and
  actions are fixed to a commit.
- `core`: road networks are invented with `Net` (metres around a point in the sea). Every rule in
  [routing.md](routing.md) has a case: bridge, river, motorway exit, other carriageway, one way, round trip, out and back.
- `data`: checks before publishing, cutting and index (`data/test_publish.py`).
- `scripts`: upload to Google Play against invented answers, version, release notes and the length of the texts for the store
  (`scripts/test_play.py`).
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

## Smooth ride and auto zoom (2026-12-29)

In the emulator, the camera noted for every picture on the Axenstrasse, 72 km/h with 1.5 m of noise beside the line:

| | 0.12.0 | 0.13.0 |
|---|---|---|
| Pictures without any movement | 64 % | 0 % |
| Mean change of the speed from picture to picture | 41 m/s | 0.4 m/s |
| Mean change of the turning | 13 degrees/s | 0.15 degrees/s |

Also braking, standing (no load), starting, leaving the route, the Gotthard tunnel without GPS, landscape and rain lock. Auto zoom at 29, 50,
72 and 119 km/h, with +, -, two fingers, switched off and flat: the saved zoom never contains it. The load of the emulator was the same as before,
but it draws without a graphics chip. Battery and look not yet tested on a real phone.

0.13.1, auto zoom with its own zoom: 79 and 85 km/h in turns moved the zoom by 0.05 in total and never back, then 31, 50 and 112 km/h, largest step
0.01 per picture. Rides that start 0, 1.5, 3 and 4 s after opening the app reach the right zoom (before the fix the map stayed far away). Also +, -,
two fingers, moved by hand, switched off and on, flat and back: the fixed zoom stays as it was.

0.13.2, one level nearer: the hairpins of the Tremola at 16 to 60 km/h. The zoom went between 17.6 on the straights and 18.5 in the bends, without
a visible step, and the map moved in nearly every picture.

## Google Play (2026-12-29)

In the emulator: signed update from 0.13.2 to 0.14.0. With a placeholder package as Google Play and installed by it, no notice about a version on
GitHub, also not after the daily check, and the list of maps still loads. Installed without a store the notice appears as before. The bundle is
signed with the upload key, the libraries are aligned to 16 KB. Not yet tested: the real upload and the APK of Google, they need the account.

## Languages (2026-12-29)

In the emulator, German, French and Italian: map, list, details, menu, map files, about, rain lock, upright, landscape and with a font of 1.3.
Long words first broke the title of the list and the names of the countries, so labels shrink where needed. Signed update from 0.14.0 to 0.15.0
keeps map and tour. Phone in German: German. Spanish, then German: German. Only Spanish: English. Changed while the app runs with a tour: the
texts follow, the tour stays. The bundle does not split by language. Not yet read by native speakers of French and Italian.
In landscape a notice on top no longer covers the speed and the limit.

## Start without a tour or a map (0.15.1, 2026-12-29)

In the emulator: first start with the question for the location, the list of countries without a tap, without internet (message and button), and
with **Check for updates** off (only the button). Slovakia loaded for real, then "Around me" by itself. Start without a tour, without GPS and
outside of the map (a notice instead of an empty map). A tour without its map, one of two tours closed, the last one closed, the only map
deleted. Signed update from 0.15.0 keeps map and tour.

## Denmark, maps only from the list (0.15.2, 2026-12-29)

- Data: 2059 fuel stations, 12,624 places for food, 3240 to sleep. A route over the Great Belt bridge (162 km): 16 random fuel stations against
  the public OSRM server, 11 within 30 m. The others were 0.17 to 0.40 km shorter in the app; sent over the way of the app, OSRM gives the same for
  three of them. Two in towns stay 0.2 to 0.3 km shorter (probably turn restrictions, not checked by hand). A track with a ferry: the
  crossing is reported as a part without a road, the places on both sides are listed.
- The published list: only the line of Denmark was added. Loaded for real with the signed 0.15.1, then "Around me" in Copenhagen by itself.
- **Map files** with one and with all countries, first screen without a map, in all four languages. Signed update from 0.15.1 keeps map and tour.

## Norway, Sweden and Finland (2026-12-30)

- Fuel stations / food / sleep: Norway 2261 / 7939 / 3500, Sweden 3145 / 19,737 / 4809, Finland 2103 / 11,324 / 2221.
- One generated tour per country (Bergen to Ålesund, Gothenburg to Stockholm, Helsinki to Tampere by Turku, 1220 km together), 14 random
  fuel stations each against the public OSRM server: 30 of 42 within 3 % or 100 m, the other 12 shorter in the app (OSRM takes the
  fastest way, the app the shortest). Sent over the way of the app, OSRM gives the same within 20 m for 11. The last one, in Helsinki, differs only in the first
  200 m (probably a turn restriction, not checked by hand).
- The ferries on the way to Ålesund are reported as parts without a road. Rovaniemi to the North Cape (707 km) with all three maps: no gap at the border.
- Loaded for real: Finland with 0.15.2, all files equal the built ones, names in German, French and Italian, "Around me" in Helsinki by itself.

## Grey map after the first download (0.15.3, 2026-12-30)

After the first map was loaded the distances were there, but the map stayed grey until the next start or a tap on **3D**. Following began before MapLibre
knew a position, so the map went to the right longitude at the equator. Three times with the fix: right at once, flat and in 3D. Also a second
country, a new start and a short ride. Earlier tests read only the texts on the screen: look at the picture too.

## Kitchens, stars and opening hours (0.16.0, 2026-12-30)

- `OpeningHours`: all 305,878 entries of the eleven countries read without a crash, 95 % with a result. About 97,000 different texts compared
  with `opening_hours.js` in a week without holidays: 96 % the same. The rest, looked at by pattern: hours after midnight, which the specification
  ends when the next day has hours of its own (we keep them), ends with `+`, and rare forms that were corrected afterwards.
- In the emulator: Innsbruck at 13:40 and 15:40, list and details in German, list in French, Italian and English, large font, landscape. New app with old places, 0.15.3 with
  new places. Signed update from 0.15.3 keeps map and tour.

## Groceries and several categories at once (0.17.0, 2026-12-31)

- Slovakia and Switzerland built again from the same sources: all other lines of `places.tsv` are identical. Version 0.16.0 gives the same lists with the old and
  the new file (calculator, and signed app in the emulator), and 0.17.0 the same as 0.16.0.
- St. Gallen to Geneva (388 km), look ahead 100 km: about 8 % more time, runs with a heap of 256 MB as before.
- Emulator, looked at the pictures: Bratislava and Lake Uri, several categories, a chosen hotel with food around it, all off, pin with all off, 360 dp with font 1.3,
  landscape, rain lock, four languages, old places. Signed update from 0.16.0 keeps map, tour and the chosen category.
- 0.17.1, "Around me" in Zurich: below the top one of several symbols stood the distance of a covered place, 400 m instead of 50 m. Now it is the right one or none.
  A chosen place counts on while moving: symbol, details and list 1.2 km, then 250 m.
- 0.17.2: near Wohlen with 1 km and nothing around the rider, a pin 10 km away: the category symbols show the first distance of the list and get back to the rider when the pin
  is removed. After the update from 0.17.1 the app loaded the new places at once, although it had looked the same day, and showed shops after the next start.
