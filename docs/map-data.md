# Map data

The app needs a data package for each region. It is built on a computer with Docker, from free OpenStreetMap data.

```bash
data/build.sh switzerland   # roads and places
data/map.sh switzerland     # map picture, and everything packed into one file
```

- The first run downloads the raw data, for Germany about 5 GB. Later runs only fetch what is new.
- The file for the phone is `data/out/switzerland.zip`.
- Large countries need a lot of memory. The limit is 32 GB, change it with `BUILD_MEMORY=24g data/build.sh france`.
- `data/out/switzerland-places.zip` has only the places. Phones that have the map need only this one.
- `data/out/switzerland-speeds.zip` has only the speed limits, for phones with a map from before version 0.10.

## Another region

Ready are Switzerland, Austria, Czechia, France, Germany, Italy and Slovakia. For another country copy `data/regions/france.conf`
and change the name and the source. For an area over borders copy `switzerland.conf` and change the box (west, south, east, north) too. The names of the sources
are the paths below <https://download.geofabrik.de/europe>.
