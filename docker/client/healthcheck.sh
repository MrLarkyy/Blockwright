#!/bin/sh
# Healthy while `serve` has its display and its API asks for the token. Other commands have no API to check.
set -u

[ -e /tmp/blockwright-serving ] || exit 0

pid=$(cat /tmp/blockwright-xvfb.pid 2> /dev/null) || exit 1
kill -0 "$pid" 2> /dev/null || exit 1

# Through the forwarder when there is one, so that a dead forwarder is unhealthy.
port=8081
[ "${BLOCKWRIGHT_API_EXPOSE:-}" = "true" ] && port=8080
status=$(curl -s -o /dev/null -w '%{http_code}' --max-time 4 "http://127.0.0.1:$port/v0/clients")
[ "$status" = "401" ]
