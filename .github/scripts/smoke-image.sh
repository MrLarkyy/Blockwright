#!/usr/bin/env bash
# Smoke test of the release image, without the EULA and without a Mojang download: smoke-image.sh IMAGE
set -u

image=${1:?usage: smoke-image.sh IMAGE}
root=$(cd "$(dirname "$0")/../.." && pwd)
work=$(mktemp -d)
name=bw-smoke-$$
failed=0
containers=()
planted=()

# Git Bash would rewrite container paths; host paths are converted by hand instead.
docker() { MSYS_NO_PATHCONV=1 command docker "$@"; }
host_path() { if command -v cygpath > /dev/null; then cygpath -m "$1"; else printf '%s' "$1"; fi; }
hardened=(--cap-drop ALL --security-opt no-new-privileges)

cleanup() {
    [ ${#containers[@]} -eq 0 ] || docker rm -f -v "${containers[@]}" > /dev/null 2>&1
    [ ${#planted[@]} -eq 0 ] || docker image rm -f "${planted[@]}" > /dev/null 2>&1
    rm -rf "$work"
}
trap cleanup EXIT

fail() { echo "FAIL: $*" >&2; failed=1; }
expect_exit() { # expected description command...
    local expected=$1 what=$2
    shift 2
    "$@" > "$work/out" 2> "$work/err" < /dev/null
    local code=$?
    [ "$code" -eq "$expected" ] || fail "$what: exit $code, expected $expected ($(head -c 300 "$work/err"))"
}
run_image() { docker run --rm "${hardened[@]}" "$@"; }

start() { # container name, docker run options...
    local container=$1
    shift
    containers+=("$container")
    docker run -d --name "$container" "${hardened[@]}" "$@" "$image" serve > /dev/null || fail "$container did not start"
}
wait_healthy() {
    local status=
    for _ in $(seq 1 90); do
        status=$(docker inspect --format '{{.State.Health.Status}}' "$1" 2> /dev/null)
        [ "$status" = healthy ] && return 0
        sleep 1
    done
    fail "$1 is not healthy after 90 s: $status"
}
published() { docker port "$1" 8080/tcp | head -n 1; }
http_status() { curl -s -o /dev/null -w '%{http_code}' --max-time 10 "$@"; }

expect_exit 0 "--version" run_image "$image" --version
grep -q "Java 25" "$work/out" || fail "--version does not report Java 25: $(cat "$work/out")"
expect_exit 0 "id" run_image --entrypoint id "$image" -u
[ "$(cat "$work/out")" = 10001 ] || fail "the image runs as uid $(cat "$work/out"), expected 10001"
expect_exit 0 "no java on the PATH" run_image --entrypoint sh "$image" -c '! command -v java'

# mcp over stdio: initialize, list the tools, close stdin -> 0, and stdout is JSON-RPC only.
printf '%s\n' \
    '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"smoke","version":"1"}}}' \
    '{"jsonrpc":"2.0","method":"notifications/initialized"}' \
    '{"jsonrpc":"2.0","id":2,"method":"tools/list"}' > "$work/mcp-in"
containers+=("$name-mcp")
docker run -i --rm --name "$name-mcp" "${hardened[@]}" "$image" mcp \
    < "$work/mcp-in" > "$work/mcp-out" 2> "$work/mcp-err"
code=$?
[ "$code" -eq 0 ] || fail "mcp stdio: exit $code ($(head -c 300 "$work/mcp-err"))"
[ "$(grep -c . "$work/mcp-out")" -eq 2 ] || fail "mcp stdio: expected 2 stdout lines: $(head -c 300 "$work/mcp-out")"
if grep -v '"jsonrpc":"2.0"' "$work/mcp-out" | grep -q .; then fail "mcp stdio: stdout holds more than JSON-RPC"; fi

# Never printed: not by this script and not by the container.
BLOCKWRIGHT_API_TOKEN=$(head -c 24 /dev/urandom | od -An -tx1 | tr -d ' \n')
export BLOCKWRIGHT_API_TOKEN

start "$name-closed" -e BLOCKWRIGHT_API_TOKEN -p 127.0.0.1::8080
wait_healthy "$name-closed"
status=$(http_status "http://$(published "$name-closed")/v0/clients")
[ "$status" = 000 ] || fail "serve without BLOCKWRIGHT_API_EXPOSE answers on the published port: HTTP $status"

start "$name-open" -e BLOCKWRIGHT_API_TOKEN -e BLOCKWRIGHT_API_EXPOSE=true -p 127.0.0.1::8080
check_exposed() {
    wait_healthy "$name-open"
    local url
    url="http://$(published "$name-open")/v0/clients"
    status=$(http_status "$url")
    [ "$status" = 401 ] || fail "exposed serve without the token: HTTP $status"
    status=$(printf 'Authorization: Bearer %s\n' "$BLOCKWRIGHT_API_TOKEN" | http_status -H @- "$url")
    [ "$status" = 200 ] || fail "exposed serve with the token: HTTP $status"
}
check_exposed
docker stop -t 60 "$name-open" > /dev/null
code=$(docker inspect --format '{{.State.ExitCode}}' "$name-open")
[ "$code" = 0 ] || fail "serve stopped by docker stop: exit $code"
docker restart "$name-open" > /dev/null
check_exposed
docker logs "$name-open" > "$work/log" 2>&1
if grep -qF -f <(printf '%s\n' "$BLOCKWRIGHT_API_TOKEN") "$work/log"; then fail "the container log holds the token"; fi

containers+=("$name-usage")
expect_exit 2 "BLOCKWRIGHT_API_EXPOSE=yes" run_image --name "$name-usage" -e BLOCKWRIGHT_API_EXPOSE=yes "$image" serve
expect_exit 2 "a short token" run_image --name "$name-usage" -e BLOCKWRIGHT_API_TOKEN=short "$image" serve
expect_exit 2 "--port" run_image --name "$name-usage" "$image" serve --port 1

# The content check must see what it is there for.
expect_exit 0 "content check of the image" "$root/docker/check-images.sh" --image "$image"
plant() { # tag suffix, path in the image
    local tag="$name-$1:planted" context="$work/$1"
    mkdir "$context"
    echo planted > "$context/planted"
    printf 'FROM %s\nCOPY planted %s\n' "$image" "$2" > "$context/Dockerfile"
    planted+=("$tag")
    docker build -q -t "$tag" "$(host_path "$context")" > /dev/null || fail "could not build the planted image $1"
    expect_exit 1 "content check of an image with $2" "$root/docker/check-images.sh" --image "$tag"
}
plant class /opt/blockwright/net/minecraft/Planted.class
plant cache /cache/planted

[ "$failed" -eq 0 ] && echo "image smoke ok: $image"
exit "$failed"
