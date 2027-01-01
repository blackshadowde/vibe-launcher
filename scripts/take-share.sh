#!/usr/bin/env bash
# Copyright 2027 blackshadowde
# SPDX-License-Identifier: GPL-3.0-or-later
#
# Takes the newest engine for sending nearby out of a copy of Closeby: scripts/take-share.sh ../closeby
# Only what runs is taken, its tests stay there. Afterwards look at `git diff share`: the places marked
# "Foldo:" are changed here and have to be kept.
set -euo pipefail
from=$(cd "$1" && pwd)
cd "$(dirname "$0")/.."
for one in core-protocol discovery-android service-android; do
    rm -rf "share/$one/src"
    mkdir -p "share/$one"
    cp -r "$from/$one/src" "share/$one/src"
    rm -rf "share/$one/src/test" "share/$one/src/androidTest"
done
git -C "$from" rev-parse --short HEAD > share/COMMIT
