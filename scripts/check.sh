#!/usr/bin/env bash
# Compiles and tests everything.
set -euo pipefail
cd "$(dirname "$0")/.."
bash -n gradle.sh routecompanion.sh data/*.sh scripts/*.sh .githooks/*
./gradle.sh -q :core:test :cli:test :app:lintDebug :app:assembleDebug
echo "All checks passed."
