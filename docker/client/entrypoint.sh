#!/bin/sh
# `serve` runs the API behind a forwarder; any other arguments go to the blockwright command line.
set -eu

if [ "${1:-}" = "serve" ]; then
    # `serve` listens on the container's loopback only, which a published port cannot reach.
    socat TCP-LISTEN:8080,fork,reuseaddr TCP:127.0.0.1:8081 &
    exec blockwright serve --port 8081
fi

exec blockwright "$@"
