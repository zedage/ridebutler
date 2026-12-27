# Map data

The app needs a data package for each region. It is built on a computer with Docker, from free OpenStreetMap data.

```bash
data/build.sh switzerland   # roads and places
data/map.sh switzerland     # map picture, and everything packed into one file
```

- The first run downloads about 4 GB. Later runs only fetch what is new.
- The file for the phone is `data/out/switzerland.zip`, about 810 MB.
- `data/out/switzerland-places.zip` has only the places. Phones that have the map need only this one.

## Another region

Copy `data/regions/switzerland.conf`, change the box (west, south, east, north) and the sources. The names of the sources
are the paths below <https://download.geofabrik.de/europe>.
