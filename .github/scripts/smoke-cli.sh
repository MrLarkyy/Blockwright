#!/usr/bin/env bash
# Smoke test of an extracted bundle on a machine without Java: smoke-cli.sh <install dir>
set -u

dir=$(cd "${1:?usage: smoke-cli.sh <install dir>}" && pwd -P)
case "$(uname -s)" in
  MINGW*|MSYS*|CYGWIN*) windows=1; bin="$dir/bin/blockwright.bat" ;;
  *) windows=0; bin="$dir/bin/blockwright" ;;
esac
work=$(mktemp -d)
failed=0
serve_pid=

# On Windows the background job is a cmd.exe that holds the real java.exe: the whole tree must go.
kill_serve() {
  [ -n "$serve_pid" ] || return 0
  if [ "$windows" -eq 1 ] && [ -r "/proc/$serve_pid/winpid" ]; then
    taskkill //F //T //PID "$(cat "/proc/$serve_pid/winpid")" > /dev/null 2>&1
  else
    kill "$serve_pid" 2> /dev/null
  fi
  serve_pid=
}

cleanup() {
  kill_serve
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

# macOS always has /usr/bin/java (a stub that looks for a JDK), so there a recording java goes first on the PATH.
java_used="$work/java-used"
if [ "$(uname -s)" = Darwin ]; then
  mkdir "$work/nojava"
  printf '#!/bin/sh\n: > "%s"\nexit 97\n' "$java_used" > "$work/nojava/java"
  chmod +x "$work/nojava/java"
  PATH="$work/nojava:$PATH"
  export PATH
elif command -v java > /dev/null 2>&1; then
  echo "FAIL: java is on the PATH, this smoke test proves nothing" >&2
  exit 1
fi
unset JAVA_HOME JDK_HOME

expect_exit 0 "--version" "$bin" --version
grep -q "Java 25" "$work/out" || fail "--version does not report Java 25: $(cat "$work/out")"
runtime_home=$(sed -n 's/.* at \(.*\))$/\1/p' "$work/out" | head -n 1)
case "$(cd "$runtime_home" 2> /dev/null && pwd -P)" in
  "$dir"/runtime) ;;
  *) fail "java.home '$runtime_home' is not inside the bundle" ;;
esac
for notice in LICENSE THIRD-PARTY-NOTICES.txt runtime/legal/java.base/LICENSE; do
  [ -f "$dir/$notice" ] || fail "the bundle has no $notice"
done
expect_exit 0 "help" "$bin" help
expect_exit 2 "no arguments" "$bin"
expect_exit 2 "unknown command" "$bin" bogus
expect_exit 2 "run missing file" "$bin" run "$work/missing.yaml"
expect_exit 1 "serve with a missing agent" "$bin" serve --agent-jar "$work/nope.jar"

if [ "$windows" -eq 0 ]; then
  [ -x "$dir/runtime/bin/java" ] && [ -x "$dir/runtime/lib/jspawnhelper" ] || fail "runtime launchers are not executable"
fi

# mcp over stdio: initialize, list the tools, close stdin -> 0, and stdout is JSON-RPC only.
printf '%s\n' \
  '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"smoke","version":"1"}}}' \
  '{"jsonrpc":"2.0","method":"notifications/initialized"}' \
  '{"jsonrpc":"2.0","id":2,"method":"tools/list"}' > "$work/mcp-in"
"$bin" mcp < "$work/mcp-in" > "$work/mcp-out" 2> "$work/mcp-err"
code=$?
[ "$code" -eq 0 ] || fail "mcp stdio: exit $code ($(head -c 300 "$work/mcp-err"))"
[ "$(grep -c . "$work/mcp-out")" -eq 2 ] || fail "mcp stdio: expected 2 stdout lines: $(head -c 300 "$work/mcp-out")"
if grep -v '"jsonrpc":"2.0"' "$work/mcp-out" | grep -q .; then fail "mcp stdio: stdout holds more than JSON-RPC"; fi
grep -q create_session "$work/mcp-out" || fail "mcp stdio: no create_session tool"

# serve: URL and token on stderr, the token is required, stop with a signal.
"$bin" serve > "$work/serve-out" 2> "$work/serve-err" < /dev/null &
serve_pid=$!
url=
token=
for _ in $(seq 1 120); do
  url=$(sed -n 's/^blockwright: API at \(.*\)$/\1/p' "$work/serve-err" | head -n 1 | tr -d '\r')
  token=$(sed -n 's/^blockwright: API token for this run: \(.*\)$/\1/p' "$work/serve-err" | head -n 1 | tr -d '\r')
  [ -n "$url" ] && [ -n "$token" ] && break
  sleep 0.5
done
if [ -z "$url" ] || [ -z "$token" ]; then
  fail "serve printed no URL and token within 60 s: $(head -c 300 "$work/serve-err")"
else
  status=$(curl -s -o /dev/null -w '%{http_code}' -H "Authorization: Bearer $token" "$url/v0/sessions")
  [ "$status" = 200 ] || fail "serve with the token: HTTP $status"
  status=$(curl -s -o /dev/null -w '%{http_code}' "$url/v0/sessions")
  [ "$status" = 401 ] || fail "serve without the token: HTTP $status"
  if [ "$windows" -eq 0 ]; then
    kill -TERM "$serve_pid"
    wait "$serve_pid"
    code=$?
    serve_pid=
    [ "$code" -eq 0 ] || fail "serve stopped by SIGTERM: exit $code"
  else
    # No signal can be sent to a console-less Windows process from bash; the in-process and Linux tests cover the stop.
    kill_serve
  fi
fi

[ ! -e "$java_used" ] || fail "the bundle ran a java from the PATH"
[ "$failed" -eq 0 ] && echo "smoke ok: $dir"
exit "$failed"
