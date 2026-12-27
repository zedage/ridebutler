#!/usr/bin/env bash
# Packs a region for the phone: the whole region, and a small file with only the places as an update for phones that have the map.
# data/pack.sh switzerland
set -euo pipefail
cd "$(dirname "$0")/.."
region=${1:?Usage: data/pack.sh REGION}
cd "data/out/$region"
python3 - "../$region" <<'END'
import sys, zipfile

PART = 1 << 30  # below 2 GB every phone can read the entries
with zipfile.ZipFile(sys.argv[1] + "-places.zip", "w", zipfile.ZIP_DEFLATED) as z:
    for name in ("region.properties", "places.tsv"):
        z.write(name)
# Stored, not compressed: the content already is
with zipfile.ZipFile(sys.argv[1] + ".zip", "w", zipfile.ZIP_STORED) as z:
    for name in ("region.properties", "roads.bin", "places.tsv"):
        z.write(name)
    with open("map.pmtiles", "rb") as map_file:
        number = 0
        while part := map_file.read(PART):
            z.writestr(f"map.pmtiles.{number:02}", part)
            number += 1
END
ls -lh "../$region.zip" "../$region-places.zip"
