# Map data

The app needs a data package for each region. It is built on a computer with Docker, from free OpenStreetMap data.

```bash
data/build.sh switzerland
```

- The first run downloads about 3.3 GB. Later runs only fetch what is new.
- The result is in `data/out/switzerland`.

## Another region

Copy `data/regions/switzerland.conf`, change the box (west, south, east, north) and the sources. The names of the sources
are the paths below <https://download.geofabrik.de/europe>.
