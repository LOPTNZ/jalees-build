#!/usr/bin/env bash
# One part of the Android try, on the emulator that is running:  bash tools/droid/part.sh <part>[@api]
P="${1%@*}"
if [ "$P" = smoke ]; then bash tools/droid/smoke.sh; else python3 tools/droid/drive.py "$P"; fi
