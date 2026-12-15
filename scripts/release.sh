#!/bin/sh
# Conuse release routine (Linux / macOS / Git Bash). See scripts/release.py for options, e.g.:
#   scripts/release.sh                 build + prepare releases/vX.Y.Z (no upload)
#   scripts/release.sh --publish       ...and create the GitHub Release
set -e
cd "$(dirname "$0")/.."
PY=$(command -v python3 || command -v python)
exec "$PY" scripts/release.py "$@"
