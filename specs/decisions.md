# Decisions

[Index](README.md) · append only

| Date | Decision | Reason |
|---|---|---|
| 2026-12-27 | Prototype first, then decide | Existing apps such as DMD2 cover a part of the wish |
| 2026-12-27 | Android only, APK, no store | For the operator and fellow riders |
| 2026-12-27 | Public repository, English first, other languages possible | Wish of the operator |
| 2026-12-27 | Own search from the whole route instead of BRouter per place | One pass gives detour and exit for all places; no limits of a bicycle router |
| 2026-12-27 | Places as TSV instead of SQLite | Small enough to filter in one pass; no dependency in `core` |
| 2026-12-27 | Region from several Geofabrik extracts | The Alps extract does not cover the Jura and northern Switzerland |
| 2026-12-27 | No INTERNET permission | Offline is the purpose, and it proves that tracks stay on the phone |
| 2026-12-27 | Map up to zoom 14 | All roads are in it; zoom 15 would double the file to 1.5 GB |
| 2026-12-27 | Region as one zip file, imported by hand | No server needed for a small group |
| 2026-12-27 | Few features, no manual needed | DMD2 was found too complex |
| 2026-12-27 | Light map by default, not the setting of the phone | A dark map is hard to read in the sun |
| 2026-12-27 | The map follows by itself on the route | Nobody wants to tap while riding |
| 2026-12-27 | Google Maps as a link, not built in | Offline app without a key; its details are one tap away |
| 2026-12-27 | "3D" is a tilted map without mountains | Real relief needs elevation data, and MapLibre Native cannot draw it |
| 2026-12-27 | Small update file for the places | Nobody copies 810 MB again for a changed list |
| 2026-12-27 | Beta instead of prototype | All planned features are there; real rides are still missing |
| 2026-12-27 | One package per country, several at once | All of Europe would be about 25 GB; copy only what the trip needs |
| 2026-12-27 | OSM numbers for junctions | Packages of different days fit together without a common build |
| 2026-12-27 | Passed places disappear | "100 m" for a station behind the rider was misleading; turning round is not an exit |
| 2026-12-27 | A moved map follows again after 20 s of riding without a touch | No tapping with gloves; time standing still is not counted |
| 2026-12-27 | Way to a place and back as a line, no spoken navigation | Fuel in remote areas needs a detour; the app stays simple |
| 2026-12-27 | Come back at most 5 km further on | Nobody wants to miss a pass because of a fuel stop |
| 2026-12-28 | Corridor also in the menu, without 0.5 km | Wish of the operator; easier to find than only in the list |
| 2026-12-28 | No corridor of 50 km | Too much memory for a phone in dense road networks: 576 to 640 MB for a 207 km tour, measured on a computer |
| 2026-12-28 | Only the section ahead is calculated, 100 km by default | Opening a long tour took long, and in dense road networks the memory was too small |
| 2026-12-28 | "Whole tour" stays as a choice | Planning at home, for example where to sleep |
| 2026-12-28 | `main` only by pull request, merged by the operator | Wish of the operator |
| 2026-12-28 | "Around me" as a switch in the list, also without a route | Something to eat right now, anywhere; nothing changes by itself while riding |
| 2026-12-28 | Google Maps with name and town, and "Exact spot" as a pin | The name alone found too many. Streets are missing in OpenStreetMap for 30 to 90 % of the places |
| 2026-12-28 | routecompanion is now RideButler, also the application id and the signing key | "Route Companion" exists and does nearly the same. Before the release few phones have to install again |
| 2026-12-28 | In a tunnel only the arrow goes on, not the distances | A traffic jam would make them too short, and riders plan their fuel with them |
| 2026-12-28 | Tunnels from the map tiles, not from `roads.bin` | Nobody has to copy the map files again |
| 2026-12-28 | Several GPX files, all visible, one active | One file per day is usual; distances over several files would be hard to understand |
| 2026-12-28 | Unknown speed limits are not shown | A guess such as 80 would be dangerously wrong in towns |
| 2026-12-28 | Speed limits as a small file of their own | Nobody has to copy the large maps again |
| 2026-12-28 | Too fast: only a red number | Wish of the operator: discreet, no sound |
| 2026-12-28 | Pin by holding the map, no question before | Gloves tap by accident; a question costs one more tap every time, a cross undoes it |
| 2026-12-28 | With a pin the symbols still count from the rider | Nobody may plan the fuel with a distance that starts somewhere else |
| 2026-12-28 | INTERNET permission after all, only to load | Copying maps by hand is too much for a release. Replaces "No INTERNET permission" and "imported by hand" of 2026-12-27 |
| 2026-12-28 | Maps in releases of a second repository on GitHub, no server of our own | Free, no limit for the traffic, nothing at home is open to the internet |
| 2026-12-28 | An index with dates and checksums instead of ETags | One request for all countries, and damaged files are noticed |
| 2026-12-28 | Loaded places are used at the next start | A list that changes while riding would confuse |
| 2026-12-28 | Asks when the network is metered, not when it is no Wi-Fi | The hotspot of a phone is Wi-Fi too and costs data |
| 2026-12-28 | A new version only opens the page | Installing by itself needs one more permission |
| 2026-12-29 | The app calculates the arrow for every picture instead of MapLibre | One new position a second was visible as a kick, and the arrow was a second late |
| 2026-12-29 | Up to 60 pictures a second instead of 30 | 30 looked uneven. Costs battery only while riding, nothing is drawn while standing |
| 2026-12-29 | Auto zoom only in 3D, on by default, + and - shift it | 3D is the view for riding, the flat map stays a calm overview |
| 2026-12-29 | Auto zoom has its own zoom, separate from the fixed one, and follows the speed without steps | Easier to understand, nearer to the road, and small changes of the speed must not move the map back and forth |
| 2026-12-29 | Auto zoom one level nearer (18.5 up to 30 km/h), zoom limit 20 | Wish of the operator after a video. The higher limit leaves room for + at low speed |
| 2026-12-29 | A merge with a new version publishes it, on Google Play and GitHub | One way for both. Replaces `scripts/publish.sh` |
| 2026-12-29 | Google gets a copy of our signing key | Phones with the app from GitHub update without installing again |
| 2026-12-29 | The APK on GitHub is the one Google built and signed | The signing key never has to be on GitHub |
| 2026-12-29 | Own script for the upload instead of an action of a third party | It would hold the access to Google Play, and the APK has to be fetched anyway |
| 2026-12-29 | `PLAY_TRACK` decides who gets a version | Closed test first, later everybody, without a change of the code |
| 2026-12-29 | German, French and Italian, chosen by the phone, no setting in the app | Wish of the operator. Informal address, German with Swiss spelling for everybody |
| 2026-12-29 | Release notes go to Google Play only in the languages of the entry there | It is not documented whether Google refuses others, and a missing translation must not stop a release |
| 2026-12-29 | Without a GPX file the app starts in "Around me", without a map with the list of countries | Wish of the operator: no buttons before something useful |
| 2026-12-29 | Maps only from GitHub, no file from the phone. Replaces "imported by hand" completely | Wish of the operator: the button looked like the way to new maps |
| 2026-12-30 | No ratings and no prices of rooms, only links | Google and Tripadvisor forbid to store them, there is no free source, and live requests would need an account, a server and tell Google where riders look |
| 2026-12-30 | Own reader for opening hours instead of a library | 95 % of the entries are simple, and everything else is better unknown than wrong |
| 2026-12-31 | Each category symbol is a switch, the list has its own button | Wish of the operator: a hotel and the restaurants around it at the same time |
| 2026-12-31 | Groceries only as supermarkets, small shops and bakeries | Enough for a picnic; butchers, farm shops and kiosks would make the list long in towns |
| 2026-12-31 | Groceries at the North Pole for older apps, instead of a second file | Older apps would stop at the unknown category. One file stays, and nobody has to update at once |
| 2026-12-31 | With a pin the category symbols count from the pin, with a violet frame. Replaces "still count from the rider" of 2026-12-28 | Wish of the operator: the list counted from the pin and the symbols did not, which looked like an error |
