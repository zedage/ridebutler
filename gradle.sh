#!/usr/bin/env bash
# Runs Gradle in a container, so nothing has to be installed. Example: ./gradle.sh :core:test
# The container stays for an hour with a warm Gradle. A second one at the same time would wait for the locks of the first.
set -euo pipefail
cd "$(dirname "$0")"
name="routecompanion-build-$(pwd | cksum | cut -d' ' -f1)"
if [ -z "$(docker ps -q -f "name=^$name\$")" ]; then
  docker image inspect routecompanion-build > /dev/null 2>&1 || docker build -t routecompanion-build docker
  mkdir -p .gradle-home/home
  docker run -d --rm --init --name "$name" -u "$(id -u):$(id -g)" -e GRADLE_USER_HOME=/src/.gradle-home -e HOME=/src/.gradle-home/home \
    -v "$PWD:/src" -w /src routecompanion-build sleep 3600 > /dev/null
fi
exec docker exec "$name" gradle --console=plain "$@"
