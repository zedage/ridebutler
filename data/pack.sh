#!/usr/bin/env bash
# Packs a region for the phone: the whole region, and small files with only the places or the speed limits for phones that have the map.
# data/pack.sh switzerland, with "small" behind it only the small files
set -euo pipefail
cd "$(dirname "$0")/.."
region=${1:?Usage: data/pack.sh REGION}
day=$(cat "data/work/$region/date")
cd "data/out/$region"
# The places can be newer than the map
sed -i '/^places=/d' region.properties
echo "places=$day" >> region.properties
python3 - "../$region" "${2:-}" <<'END'
import sys, zipfile

PART = 1 << 30  # below 2 GB every phone can read the entries
with zipfile.ZipFile(sys.argv[1] + "-places.zip", "w", zipfile.ZIP_DEFLATED) as z:
    for name in ("region.properties", "places.tsv"):
        z.write(name)
with zipfile.ZipFile(sys.argv[1] + "-speeds.zip", "w", zipfile.ZIP_DEFLATED) as z:
    for name in ("region.properties", "speeds.bin"):
        z.write(name)
if sys.argv[2] == "small":
    sys.exit()
# Stored, not compressed: the content already is
with zipfile.ZipFile(sys.argv[1] + ".zip", "w", zipfile.ZIP_STORED) as z:
    for name in ("region.properties", "roads.bin", "places.tsv", "speeds.bin"):
        z.write(name)
    with open("map.pmtiles", "rb") as map_file:
        number = 0
        while part := map_file.read(PART):
            z.writestr(f"map.pmtiles.{number:02}", part)
            number += 1
END
ls -lh "../$region"*.zip
