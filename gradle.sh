#!/usr/bin/env bash
# Runs Gradle in a container, so nothing has to be installed. Example: ./gradle.sh :core:test
# The container stays for an hour with a warm Gradle. A second one at the same time would wait for the locks of the first.
set -euo pipefail
cd "$(dirname "$0")"
name="routecompanion-gradle-$(pwd | cksum | cut -d' ' -f1)"
if [ -z "$(docker ps -q -f "name=^$name\$")" ]; then
  mkdir -p .gradle-home
  docker run -d --rm --init --name "$name" -u "$(id -u):$(id -g)" -e GRADLE_USER_HOME=/src/.gradle-home -e HOME=/tmp \
    -v "$PWD:/src" -w /src gradle:9.9.4-jdk21-corretto sleep 3600 > /dev/null
fi
exec docker exec "$name" gradle --console=plain "$@"
