#!/usr/bin/env bash
# A scenario and screenshots with the image against a Paper server that already runs (this script accepts no EULA):
# scenario-image.sh IMAGE PAPER_CONTAINER OUT_DIR
set -u

usage="usage: scenario-image.sh IMAGE PAPER_CONTAINER OUT_DIR"
image=${1:?$usage}
paper=${2:?$usage}
out=${3:?$usage}
mkdir -p "$out"
root=$(cd "$(dirname "$0")/../.." && pwd)
python=${PYTHON:-python3}
name=bw-scenario-$$
volume=$name-cache
online=$name-online
offline=$name-offline
serve=$name-serve

# Git Bash would rewrite container paths; host paths are converted by hand instead.
docker() { MSYS_NO_PATHCONV=1 command docker "$@"; }
host_path() { if command -v cygpath > /dev/null; then cygpath -m "$1"; else printf '%s' "$1"; fi; }
hardened=(--cap-drop ALL --security-opt no-new-privileges)

cleanup() {
    docker rm -f -v "$serve" "$name-run" > /dev/null 2>&1
    for network in "$online" "$offline"; do
        docker network disconnect -f "$network" "$paper" > /dev/null 2>&1
        docker network rm "$network" > /dev/null 2>&1
    done
    docker volume rm "$volume" > /dev/null 2>&1
}
trap cleanup EXIT

fail() {
    echo "FAIL: $*" >&2
    exit 1
}

docker volume create "$volume" > /dev/null || fail "no volume"
docker network create "$online" > /dev/null || fail "no network"
docker network create --internal "$offline" > /dev/null || fail "no internal network"
docker network connect --alias paper "$online" "$paper" || fail "cannot connect $paper"
docker network connect --alias paper "$offline" "$paper" || fail "cannot connect $paper"

scenario() { # network, description
    docker run --rm --name "$name-run" "${hardened[@]}" --stop-timeout 60 --network "$1" -v "$volume:/cache" \
        -v "$(host_path "$root/docker/scenarios/join.yaml"):/scenario.yaml:ro" \
        "$image" run /scenario.yaml --server paper:25565 || fail "scenario $2: exit $?"
}
scenario "$online" "with an empty volume"
docker run --rm "${hardened[@]}" -v "$volume:/cache" --entrypoint sh "$image" \
    -c 'ls /cache/blockwright/versions/*/*.jar' || fail "the first run left no client in the volume"
# No internet on this network: a pass proves the cache was used.
scenario "$offline" "with a filled volume and no internet"

BLOCKWRIGHT_API_TOKEN=$(head -c 24 /dev/urandom | od -An -tx1 | tr -d ' \n')
export BLOCKWRIGHT_API_TOKEN
docker run -d --name "$serve" "${hardened[@]}" --network "$online" -v "$volume:/cache" \
    -e BLOCKWRIGHT_API_TOKEN -e BLOCKWRIGHT_API_EXPOSE=true -p 127.0.0.1::8080 "$image" serve > /dev/null ||
    fail "serve did not start"
url="http://$(docker port "$serve" 8080/tcp | head -n 1)/v0"

api() { printf 'Authorization: Bearer %s\n' "$BLOCKWRIGHT_API_TOKEN" | curl -s --max-time 150 -H @- "$@"; }
field() { "$python" -I -c 'import json, sys; print(json.load(sys.stdin).get(sys.argv[1], ""))' "$1" | tr -d '\r'; }

for _ in $(seq 1 60); do
    [ "$(api -o /dev/null -w '%{http_code}' "$url/clients")" = 200 ] && break
    sleep 1
done
session=$(api -d '{"server":{"host":"paper","port":25565},"profile":"snapshot"}' \
    -H 'Content-Type: application/json' "$url/sessions" | field id)
[ -n "$session" ] || fail "no session was created"
state=
for _ in $(seq 1 300); do
    state=$(api "$url/sessions/$session" | field state)
    case $state in ready | ended) break ;; esac
    sleep 2
done
[ "$state" = ready ] || fail "the snapshot session is '$state', not ready: $(api "$url/sessions/$session")"

screenshot() { # format
    api -o "$(host_path "$out")/screenshot.$1" -w '%{http_code}' "$url/sessions/$session/screenshot?format=$1"
}
status=$(screenshot png)
[ "$status" = 200 ] || fail "PNG screenshot: HTTP $status $(head -c 300 "$out/screenshot.png")"
# 854x480 and more than one colour: a black or flat frame is one.
"$python" -I - "$(host_path "$out")/screenshot.png" << 'PYTHON' || fail "the PNG screenshot is not a picture"
import struct, sys, zlib

data = open(sys.argv[1], "rb").read()
assert data[:8] == b"\x89PNG\r\n\x1a\n", "no PNG signature"
position, header, packed = 8, None, b""
while position < len(data):
    length, kind = struct.unpack(">I4s", data[position:position + 8])
    body = data[position + 8:position + 8 + length]
    if kind == b"IHDR":
        header = struct.unpack(">IIBBBBB", body)
    elif kind == b"IDAT":
        packed += body
    position += 12 + length
width, height, depth, colour, _, _, interlace = header
assert (width, height) == (854, 480), "size %dx%d" % (width, height)
assert depth == 8 and colour in (2, 6) and interlace == 0, "unexpected PNG layout"
step = 3 if colour == 2 else 4
stride = width * step
raw = zlib.decompress(packed)
previous = bytearray(stride)
colours = set()
for y in range(height):
    kind = raw[y * (stride + 1)]
    line = bytearray(raw[y * (stride + 1) + 1:(y + 1) * (stride + 1)])
    for i in range(stride):
        left = line[i - step] if i >= step else 0
        up = previous[i]
        corner = previous[i - step] if i >= step else 0
        if kind == 1:
            line[i] = (line[i] + left) & 255
        elif kind == 2:
            line[i] = (line[i] + up) & 255
        elif kind == 3:
            line[i] = (line[i] + (left + up) // 2) & 255
        elif kind == 4:
            estimate = left + up - corner
            nearest = min((left, up, corner), key=lambda value: abs(estimate - value))
            line[i] = (line[i] + nearest) & 255
    colours.update(bytes(line[i:i + 3]) for i in range(0, stride, step))
    if len(colours) > 1:
        break
    previous = line
assert len(colours) > 1, "one flat colour"
PYTHON

# The WebP codec has no native library for ARM64.
expected=200
[ "$(docker image inspect --format '{{.Architecture}}' "$image")" = arm64 ] && expected=501
status=$(screenshot webp)
[ "$status" = "$expected" ] || fail "WebP screenshot: HTTP $status, expected $expected"

docker stop -t 60 "$serve" > /dev/null
echo "image scenario ok: $image, screenshots in $out"
