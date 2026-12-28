#!/usr/bin/env bash
# Builds the data new and offers it to the app, as files of a release of the repository ridebutler-maps:
#   data/publish.sh places                  the places of all countries, every week
#   data/publish.sh maps slovakia austria   everything of these countries, every few months
# NO_BUILD=1 takes what is in data/out. DRY_RUN=1 checks everything and uploads nothing.
# FORCE=1 after a look at the data: publishes although much is missing compared with the last time.
set -euo pipefail
cd "$(dirname "$0")/.."
kind=${1:-}
case "$kind" in places | maps) ;; *) echo "Usage: data/publish.sh places|maps [REGION...]" >&2; exit 2 ;; esac
shift
[ $# -gt 0 ] || set -- $(basename -s .conf data/regions/*.conf)
# Two runs at the same time would overwrite each other
mkdir -p data/work
exec 9> data/work/publish.lock
flock -n 9 || { echo "Another run is not finished yet" >&2; exit 1; }

built=() failed=()
for region in "$@"; do
  if [ -n "${NO_BUILD:-}" ]; then built+=("$region"); continue; fi
  # One country that fails does not stop the others
  if [ "$kind" = maps ]; then
    if FRESH=1 data/build.sh "$region" && data/map.sh "$region"; then built+=("$region"); else failed+=("$region"); fi
  else
    if data/build.sh "$region" && data/pack.sh "$region" small; then built+=("$region"); else failed+=("$region"); fi
  fi
done
if [ ${#built[@]} -gt 0 ]; then python3 data/publish.py "$kind" "${built[@]}" || failed+=("see above"); fi
if [ ${#failed[@]} -gt 0 ]; then echo "Not published: ${failed[*]}" >&2; exit 1; fi
