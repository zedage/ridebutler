#!/usr/bin/env bash
# Builds the data package of a region: data/build.sh switzerland
set -euo pipefail
cd "$(dirname "$0")/.."
region=${1:?Usage: data/build.sh REGION}
[ -f "data/regions/$region.conf" ] || { echo "No such region: $region" >&2; exit 2; }
docker build -q -t ridebutler-data data > /dev/null
docker run --rm -u "$(id -u):$(id -g)" -e OFFLINE="${OFFLINE:-}" -e FRESH="${FRESH:-}" -v "$PWD:/src" ridebutler-data bash /src/data/extract.sh "$region"
./gradle.sh -q :cli:installDist
docker run --rm -i -u "$(id -u):$(id -g)" -e JAVA_OPTS="-Xmx${BUILD_MEMORY:-32g}" -v "$PWD:/src" -w /src gradle:9.9.4-jdk21-corretto \
  cli/build/install/ridebutler/bin/ridebutler build "data/out/$region" < "data/work/$region/region.opl"
rm "data/work/$region/region.opl" # large, and quickly made again
ls -lh "data/out/$region"
