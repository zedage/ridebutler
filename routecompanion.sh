#!/usr/bin/env bash
# Command line version in a container. The GPX file is passed read-only. Example: see docs/usage.md
set -euo pipefail
root="$(cd "$(dirname "$0")" && pwd)"
args=()
mounts=()
while [ $# -gt 0 ]; do
  case "$1" in
    --gpx)
      path="$(realpath -- "${2:?missing value for $1}")"
      mounts+=(-v "$path:/in/gpx:ro")
      args+=("$1" /in/gpx)
      shift 2
      ;;
    --region)
      IFS=, read -ra regions <<< "${2:?missing value for $1}"
      inside=
      for i in "${!regions[@]}"; do
        mounts+=(-v "$(realpath -- "${regions[i]}"):/in/region$i:ro")
        inside+=",/in/region$i"
      done
      args+=("$1" "${inside#,}")
      shift 2
      ;;
    --csv | --ways)
      path="$(realpath -- "${2:?missing value for $1}")"
      mounts+=(-v "$(dirname "$path"):/out")
      args+=("$1" "/out/$(basename "$path")")
      shift 2
      ;;
    *) args+=("$1"); shift ;;
  esac
done
[ -x "$root/cli/build/install/routecompanion/bin/routecompanion" ] || "$root/gradle.sh" -q :cli:installDist
exec docker run --rm -u "$(id -u):$(id -g)" -v "$root:/src:ro" "${mounts[@]}" -w /src gradle:9.9.4-jdk21-corretto \
  cli/build/install/routecompanion/bin/routecompanion "${args[@]}"
