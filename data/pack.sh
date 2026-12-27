#!/usr/bin/env bash
# Packs a region for the phone: the whole region, and a small file with only the places as an update for phones that have the map.
# data/pack.sh switzerland
set -euo pipefail
cd "$(dirname "$0")/.."
region=${1:?Usage: data/pack.sh REGION}
cd "data/out/$region"
rm -f "../$region.zip" "../$region-places.zip"
# Stored, not compressed: the content already is
python3 -m zipfile -c "../$region.zip" region.properties roads.bin places.tsv map.pmtiles
python3 - "../$region-places.zip" <<'END'
import sys, zipfile
with zipfile.ZipFile(sys.argv[1], "w", zipfile.ZIP_DEFLATED) as z:
    for name in ("region.properties", "places.tsv"):
        z.write(name)
END
ls -lh "../$region.zip" "../$region-places.zip"
