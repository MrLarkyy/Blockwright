#!/usr/bin/env bash
# Runs a command on the display the snapshot client renders on: a private Xvfb when the previous step found its GLX
# usable (SNAPSHOT_XVFB=1), else the Xorg dummy display :99 the job started.
set -euo pipefail
if [ "${SNAPSHOT_XVFB:-}" = 1 ]; then
  exec xvfb-run -a -s "-screen 0 1280x720x24" "$@"
fi
DISPLAY=:99 exec "$@"
