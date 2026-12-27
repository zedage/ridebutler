#!/usr/bin/env bash
# Cuts the map of a region out of the daily Protomaps build and packs everything for the phone.
# data/map.sh switzerland, after data/build.sh switzerland
set -euo pipefail
cd "$(dirname "$0")/.."
region=${1:?Usage: data/map.sh REGION}
BBOX=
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
if [ -n "$BBOX" ]; then
  area=(--bbox="$BBOX")
else
  # shellcheck disable=SC2086
  python3 data/poly.py $(for s in $SOURCES; do echo "data/work/sources/${s//\//_}.poly"; done) > "$out/area.geojson"
  area=(--region=/out/area.geojson)
fi
docker run --rm -u "$(id -u):$(id -g)" -v "$PWD/$out:/out" protomaps/go-pmtiles:v1.31.2 \
  extract "https://build.protomaps.com/$build.pmtiles" /out/map.part "${area[@]}" --maxzoom=14 --quiet
mv "$out/map.part" "$out/map.pmtiles"
printf 'format=2\nid=%s\nname=%s\ndate=%s\n' "$region" "$NAME" "$(date -u -d "$build" +%F)" > "$out/region.properties"
data/pack.sh "$region"
