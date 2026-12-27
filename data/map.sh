#!/usr/bin/env bash
# Cuts the map of a region out of the daily Protomaps build and packs everything into one file for the phone.
# data/map.sh switzerland, after data/build.sh switzerland
set -euo pipefail
cd "$(dirname "$0")/.."
region=${1:?Usage: data/map.sh REGION}
# shellcheck source=/dev/null
. "data/regions/$region.conf"
out="data/out/$region"
[ -s "$out/roads.bin" ] || { echo "Run data/build.sh $region first" >&2; exit 2; }
for days in 0 1 2 3; do
  build=$(date -u -d "-$days days" +%Y%m%d)
  curl -sfI "https://build.protomaps.com/$build.pmtiles" > /dev/null && break
  build=
done
[ -n "$build" ] || { echo "No Protomaps build found" >&2; exit 1; }
docker run --rm -u "$(id -u):$(id -g)" -v "$PWD/$out:/out" protomaps/go-pmtiles:v1.31.2 \
  extract "https://build.protomaps.com/$build.pmtiles" /out/map.part --bbox="$BBOX" --maxzoom=14
mv "$out/map.part" "$out/map.pmtiles"
printf 'format=1\nname=%s\ndate=%s\n' "$NAME" "$(date -u -d "$build" +%F)" > "$out/region.properties"
# Stored, not compressed: the content already is
rm -f "data/out/$region.zip"
(cd "$out" && python3 -m zipfile -c "../$region.zip" region.properties roads.bin places.tsv map.pmtiles)
ls -lh "data/out/$region.zip"
