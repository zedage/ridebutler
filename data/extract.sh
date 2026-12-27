#!/usr/bin/env bash
# Runs in the container of data/Dockerfile: downloads the sources of a region and writes the roads and places as OPL.
set -euo pipefail
region=$1
# shellcheck source=/dev/null
. "/src/data/regions/$region.conf"
export BBOX
work=/src/data/work/$region
mkdir -p "$work"
cd "$work"

one() {
  file=${1//\//_}
  # -z: download only if the server has a newer file
  curl -sSfL --retry 3 -R -z "$file.osm.pbf" -o "$file.osm.pbf.part" "https://download.geofabrik.de/europe/$1-latest.osm.pbf"
  if [ -s "$file.osm.pbf.part" ]; then mv "$file.osm.pbf.part" "$file.osm.pbf"; else rm -f "$file.osm.pbf.part"; fi
  if [ ! -s "$file.small.pbf" ] || [ "$file.osm.pbf" -nt "$file.small.pbf" ]; then
    osmium extract --no-progress -O -b "$BBOX" -o "$file.clip.pbf" "$file.osm.pbf"
    osmium tags-filter --no-progress -O -o "$file.small.pbf" "$file.clip.pbf" w/highway n/barrier \
      nwr/amenity=fuel,restaurant,fast_food,cafe nwr/tourism=hotel,guest_house,motel,hostel,camp_site,alpine_hut
    rm "$file.clip.pbf"
  fi
  if [ ! -s "$file.towns.pbf" ] || [ "$file.osm.pbf" -nt "$file.towns.pbf" ]; then
    osmium tags-filter --no-progress -O -R -o "$file.towns.pbf" "$file.osm.pbf" n/place=city,town,village
  fi
  echo "done: $1"
}
export -f one
# Two at a time: friendly to the server and to the memory of the computer
echo "$SOURCES" | xargs -n1 | xargs -P2 -I{} bash -euo pipefail -c 'one {}'

osmium merge --no-progress -O -o merged.pbf ./*.small.pbf ./*.towns.pbf
osmium add-locations-to-ways --no-progress -O -o located.pbf merged.pbf
osmium cat --no-progress -O -f opl,add_metadata=false,locations_on_ways=true -o region.opl located.pbf
osmium fileinfo -g header.option.osmosis_replication_timestamp switzerland.osm.pbf > date.txt 2>/dev/null || date -u +%FT%TZ > date.txt
rm merged.pbf located.pbf
