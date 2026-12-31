#!/bin/sh
# `run`, `serve` and `mcp` start clients and get a virtual display; `serve` can be exposed through a forwarder.
# Any other arguments go straight to the blockwright command line.
set -eu

# /tmp survives `docker restart`.
rm -f /tmp/blockwright-display /tmp/blockwright-xvfb.pid /tmp/blockwright-serving

command=${1:-}
case $command in
    run | serve | mcp) ;;
    *) exec blockwright "$@" ;;
esac

# For `run`, exit 1 means "scenario failed", so a broken environment is 3.
setup_failed() {
    echo "blockwright: $1" >&2
    if [ "$command" = "run" ]; then exit 3; fi
    exit 1
}

expose=
if [ "$command" = "serve" ]; then
    case ${BLOCKWRIGHT_API_EXPOSE:-false} in
        true) expose=true ;;
        false) ;;
        *)
            echo "blockwright: BLOCKWRIGHT_API_EXPOSE must be 'true' or 'false'" >&2
            exit 2
            ;;
    esac
    for argument in "$@"; do
        case $argument in
            --port | --port=*)
                echo "blockwright: the port is fixed in this image; publish container port 8080" >&2
                exit 2
                ;;
        esac
    done
    : > /tmp/blockwright-serving
fi

[ -w /cache ] || setup_failed "/cache is not writable; the image runs as uid 10001"

# The subshells hand Xvfb and socat to tini, which reaps them: the JVM that replaces this shell would not.
# Nothing may reach stdin or stdout, which carry the MCP protocol.
(
    Xvfb -displayfd 3 -screen 0 1280x720x24 -nolisten tcp 3> /tmp/blockwright-display < /dev/null > /dev/null 2>&1 &
    echo $! > /tmp/blockwright-xvfb.pid
)
xvfb=$(cat /tmp/blockwright-xvfb.pid)
waited=0
# The display number is complete once its newline is there.
while [ "$(wc -l < /tmp/blockwright-display)" -eq 0 ]; do
    if [ "$waited" -ge 300 ] || ! kill -0 "$xvfb" 2> /dev/null; then
        setup_failed "the X server (Xvfb) did not start"
    fi
    waited=$((waited + 1))
    sleep 0.1
done
DISPLAY=:$(cat /tmp/blockwright-display)
export DISPLAY

if [ "$command" = "serve" ]; then
    # `serve` listens on the container's loopback only, which a published port cannot reach.
    if [ -n "$expose" ]; then
        (socat TCP-LISTEN:8080,fork,reuseaddr TCP:127.0.0.1:8081 < /dev/null &)
    fi
    exec blockwright "$@" --port 8081
fi

exec blockwright "$@"
