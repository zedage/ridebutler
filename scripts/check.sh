#!/usr/bin/env bash
# Compiles and tests everything.
set -euo pipefail
cd "$(dirname "$0")/.."
bash -n gradle.sh ridebutler.sh data/*.sh scripts/*.sh .githooks/*
python3 -m unittest discover -q data
python3 -m unittest discover -q scripts
./gradle.sh -q :core:test :cli:test :app:lintDebug :app:assembleDebug
echo "All checks passed."
