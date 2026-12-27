"""Turns border files of Geofabrik (.poly) into one GeoJSON MultiPolygon on the standard output."""
import json
import sys

polygons = []
for path in sys.argv[1:]:
    ring, hole = None, False
    for line in open(path).read().splitlines()[1:]:
        if line.strip() == "END":
            if ring:
                if hole:
                    polygons[-1].append(ring)
                else:
                    polygons.append([ring])
            ring = None
        elif ring is None:
            ring, hole = [], line.startswith("!")
        else:
            ring.append([float(x) for x in line.split()])
json.dump({"type": "MultiPolygon", "coordinates": polygons}, sys.stdout)
