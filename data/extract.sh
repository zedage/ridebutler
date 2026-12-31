#!/usr/bin/env bash
# Runs in the container of data/Dockerfile: downloads the sources of a region and writes the roads and places as OPL.
set -euo pipefail
region=$1
BBOX=
# shellcheck source=/dev/null
. "/src/data/regions/$region.conf"
export BBOX
export sources=/src/data/work/sources
work=/src/data/work/$region
mkdir -p "$work" "$sources"
cd "$work"

# Brings a source up to date with the daily changes. Fails if there is no source yet or the changes do not reach back that far.
changes() {
  [ -s "$1" ] || return 1
  for _ in 1 2 3 4 5 6 7 8; do
    local result=0
    pyosmium-up-to-date --size 500 --socket-timeout 60 "$1" || result=$?
    # 1: there is more to fetch
    [ "$result" = 1 ] || return "$result"
  done
  return 1
}
export -f changes

# A change of the filter below counts too
self=$(realpath "$0")
export self

one() {
  file=${1//\//_}
  raw="$sources/$file.osm.pbf"
  # OFFLINE=1: the sources of the last run, so that the result fits to an earlier build
  if [ -z "${OFFLINE:-}" ]; then
    # Only the changes since the last run, friendly to the server. FRESH=1 downloads everything again.
    if [ -n "${FRESH:-}" ] || ! changes "$raw"; then
      # -z: download only if the server has a newer file
      curl -sSfL --retry 3 -R -z "$raw" -o "$raw.new" "https://download.geofabrik.de/europe/$1-latest.osm.pbf"
      if [ -s "$raw.new" ]; then mv "$raw.new" "$raw"; else rm -f "$raw.new"; fi
    fi
    [ -s "$sources/$file.poly" ] || curl -sSfL --retry 3 -o "$sources/$file.poly" "https://download.geofabrik.de/europe/$1.poly"
  fi
  if [ ! -s "$file.small.pbf" ] || [ "$raw" -nt "$file.small.pbf" ] || [ "$self" -nt "$file.small.pbf" ]; then
    from=$raw
    if [ -n "$BBOX" ]; then
      osmium extract --no-progress -O -b "$BBOX" -o "$file.clip.pbf" "$raw"
      from="$file.clip.pbf"
    fi
    osmium tags-filter --no-progress -O -o "$file.small.pbf" "$from" w/highway n/barrier n/place=city,town,village \
      nwr/amenity=fuel,restaurant,fast_food,cafe nwr/tourism=hotel,guest_house,motel,hostel,camp_site,alpine_hut \
      nwr/shop=supermarket,convenience,bakery
    rm -f "$file.clip.pbf"
  fi
  echo "done: $1"
}
export -f one
# Two at a time: friendly to the server and to the memory of the computer
echo "$SOURCES" | xargs -n1 | xargs -P2 -I{} bash -euo pipefail -c 'one {}'

osmium merge --no-progress -O -o merged.pbf ./*.small.pbf
osmium add-locations-to-ways --no-progress -O -o located.pbf merged.pbf
osmium cat --no-progress -O -f opl,add_metadata=false,locations_on_ways=true -o region.opl located.pbf
rm merged.pbf located.pbf

# Day of the oldest source: the places are at least from this day
for s in $SOURCES; do
  osmium fileinfo -g header.option.osmosis_replication_timestamp "$sources/${s//\//_}.osm.pbf"
done | sort | head -1 | cut -c1-10 > date
grep -qxE '[0-9]{4}-[0-9]{2}-[0-9]{2}' date
