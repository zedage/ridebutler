# Usage

The app is not ready yet. The calculation can be tried on a computer with Docker.

1. Build the map data once: [Map data](map-data.md).
2. Export your tour as a GPX **track**. A route with only a few waypoints does not say which roads you take.
3. Ask for fuel stations:

```bash
./routecompanion.sh list --region data/out/switzerland --gpx ~/tour.gpx --category fuel --corridor 5
```

| Column | Meaning |
|---|---|
| route km | where you leave the route, counted from the start of the track |
| ahead | how far that is from where you are (`--from`) |
| detour | from the route to the place, on the road, one way |
| back | the shortest way from the place back to the route |

| Option | Values |
|---|---|
| `--category` | `fuel`, `food`, `sleep` |
| `--corridor` | longest detour in kilometres, up to 20 |
| `--from` | your position on the route in kilometres |
| `--track` | number of the track, if the file has several |
| `--csv` | also writes the list to a file, in metres |

"No known road" means: the track does not follow a road there that a motorcycle may use.
