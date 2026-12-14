#!/usr/bin/env bash
#
# ap-test.sh — one-command build-and-test loop for the Accident-Prone plugin.
#
# Usage:
#   tools/ap-test.sh <subcommand> [args...]
#
# Subcommands:
#   build                 rsync the repo into $AP_TEST_DIR/build (excluding
#                         .git, target, .worktrees, site, docs), run
#                         `mvn -o -B -q clean package` there (offline), log to
#                         $AP_TEST_DIR/build.log, then print the total
#                         tests/failures/errors summed from
#                         target/surefire-reports/*.txt. Exits non-zero if the
#                         build or any test failed.
#   deploy                copy the freshly built jar from build/target into
#                         both test servers' plugins folders, removing older
#                         Accident-Prone-*.jar files there first.
#   up                    docker compose up -d in $AP_TEST_DIR.
#   down                  docker compose down in $AP_TEST_DIR.
#   restart               docker compose restart in $AP_TEST_DIR.
#   wait                  poll each container's logs until a line containing
#                         'Done (' appears (server finished starting). 180 s
#                         timeout; exits non-zero on timeout.
#   logs [1214|26|both]   docker logs for the given container(s) (default:
#                         both), filtered to lines mentioning Accident-Prone,
#                         ERROR, WARN, Exception, 'Caused by' or 'Error
#                         occurred while enabling', with known noise lines
#                         dropped.
#   rcon <1214|26|both> <command...>
#                         run an in-game command via rcon-cli inside the
#                         container(s).
#   all                   build, deploy, restart, wait, logs — then exit
#                         non-zero if either server log shows an ERROR or
#                         Exception line mentioning Accident-Prone or
#                         com.storynook, or 'Error occurred while enabling'.
#   help                  show this help.
#
# Environment overrides (all optional):
#   AP_REPO       source repo to build from (default: the repo this script
#                 lives in, i.e. the parent of tools/).
#   AP_TEST_DIR   scratch/test area (default: ~/ap-compat-test). Everything
#                 this script creates or deletes lives under this directory.
#   AP_C1214      container name for the 1.21.4 server (default: ap-compat-1214)
#   AP_C26        container name for the 26.3 server (default: ap-compat-26)
#   AP_DATA1214   data dir for the 1.21.4 server (default: $AP_TEST_DIR/s1214)
#   AP_DATA26     data dir for the 26.3 server (default: $AP_TEST_DIR/s26)
#   AP_WAIT_TIMEOUT  seconds to wait for 'Done (' in server logs (default: 180)
#
# Notes:
#   - No sudo, no network access (maven runs with -o / offline).
#   - Never deletes anything outside $AP_TEST_DIR.
#   - Expects $AP_TEST_DIR to contain a docker-compose file defining the two
#     server containers, each with a plugins/ folder under its data dir.
#
set -euo pipefail

# ---------------------------------------------------------------- settings --
# Default AP_REPO: the repo this script lives in (parent of tools/).
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
AP_REPO="${AP_REPO:-$(cd "$SCRIPT_DIR/.." && pwd)}"
AP_TEST_DIR="${AP_TEST_DIR:-$HOME/ap-compat-test}"

AP_C1214="${AP_C1214:-ap-compat-1214}"
AP_C26="${AP_C26:-ap-compat-26}"
# Compose service names for the two containers above.
AP_SVC1214="${AP_SVC1214:-ap1214}"
AP_SVC26="${AP_SVC26:-ap26}"
AP_DATA1214="${AP_DATA1214:-$AP_TEST_DIR/s1214}"
AP_DATA26="${AP_DATA26:-$AP_TEST_DIR/s26}"
AP_WAIT_TIMEOUT="${AP_WAIT_TIMEOUT:-180}"

AP_BUILD_DIR="$AP_TEST_DIR/build"
AP_BUILD_LOG="$AP_TEST_DIR/build.log"
AP_JAR_GLOB="Accident-Prone-*.jar"
# Timestamp file: docker logs are filtered with --since this value so output
# from before the last up/restart is ignored.
AP_LOG_SINCE_FILE="$AP_TEST_DIR/logs-since"

# ------------------------------------------------------------ log filtering --
# Lines we keep if they mention any of these:
AP_LOG_KEEP_PATTERN='Accident-Prone|ERROR|WARN|Exception|Caused by|Error occurred while enabling'
# Lines we drop even if they match the keep pattern (known noise):
AP_LOG_NOISE_PATTERN='Loaded sound|No key layers|Advanced terminal'

# Filter docker logs (stderr+stdout merged) through keep/noise patterns.
# Never fails the script when grep finds nothing (hence the `|| true`).
# Only shows logs since the last up/restart (see AP_LOG_SINCE_FILE).
filter_logs() {
  local logs
  logs="$(docker_logs "$1")" || true
  printf '%s\n' "$logs" \
    | { grep -E "$AP_LOG_KEEP_PATTERN" || true; } \
    | { grep -Ev "$AP_LOG_NOISE_PATTERN" || true; }
}

# docker logs for a container, limited to the last up/restart when the
# timestamp file exists (no --since otherwise).
docker_logs() {
  if [ -f "$AP_LOG_SINCE_FILE" ]; then
    docker logs --since "$(cat "$AP_LOG_SINCE_FILE")" "$1" 2>&1
  else
    docker logs "$1" 2>&1
  fi
}

# Record the current UTC timestamp so later `docker logs` calls only show
# output produced after this point.
mark_log_since() {
  mkdir -p "$AP_TEST_DIR"
  date -u +%Y-%m-%dT%H:%M:%SZ >"$AP_LOG_SINCE_FILE"
}

# ------------------------------------------------------------- subcommands --

cmd_build() {
  echo "==> Building $AP_REPO into $AP_BUILD_DIR"
  mkdir -p "$AP_BUILD_DIR"
  rsync -a --delete \
    --exclude '.git' \
    --exclude 'target' \
    --exclude '.worktrees' \
    --exclude 'site' \
    --exclude 'docs' \
    "$AP_REPO"/ "$AP_BUILD_DIR"/

  echo "==> mvn -o -B -q clean package (log: $AP_BUILD_LOG)"
  if ! (cd "$AP_BUILD_DIR" && mvn -o -B -q clean package) >"$AP_BUILD_LOG" 2>&1; then
    echo "BUILD FAILED — see $AP_BUILD_LOG (tail):"
    tail -n 40 "$AP_BUILD_LOG" || true
    exit 1
  fi

  # Summarize surefire results.
  local reports="$AP_BUILD_DIR/target/surefire-reports"
  local tests=0 failures=0 errors=0 skipped=0
  if compgen -G "$reports/*.txt" >/dev/null 2>&1; then
    # Extract a number after a label from a "Tests run: ..." line; 0 if absent.
    num() { local v; v="$(sed -n "s/.*$2: \([0-9]\+\).*/\1/p" <<<"$1")"; echo "${v:-0}"; }
    while IFS= read -r line; do
      tests=$((tests + $(num "$line" 'Tests run')))
      failures=$((failures + $(num "$line" 'Failures')))
      errors=$((errors + $(num "$line" 'Errors')))
      skipped=$((skipped + $(num "$line" 'Skipped')))
    done < <(grep -h '^Tests run:' "$reports"/*.txt || true)
  else
    echo "No surefire reports found in $reports"
  fi

  echo "Tests: $tests, Failures: $failures, Errors: $errors, Skipped: $skipped"

  if [ "$failures" -gt 0 ] || [ "$errors" -gt 0 ]; then
    echo "TESTS FAILED — see $reports"
    exit 1
  fi
  echo "==> Build OK"
}

cmd_deploy() {
  # Pick exactly one Accident-Prone-*.jar, excluding -sources and original- jars.
  local jar count
  jar="$(find "$AP_BUILD_DIR/target" -maxdepth 1 -name "$AP_JAR_GLOB" -print 2>/dev/null \
    | { grep -v -- '-sources' || true; } \
    | { grep -v -- 'original-' || true; })"
  count="$(printf '%s' "$jar" | { grep -c . || true; })"
  if [ "$count" -ne 1 ]; then
    echo "Expected exactly one $AP_JAR_GLOB (excluding *-sources.jar and original-*.jar) in $AP_BUILD_DIR/target, found $count — run 'build' first." >&2
    exit 1
  fi
  echo "==> Deploying $(basename "$jar")"
  local dir
  for dir in "$AP_DATA1214/plugins" "$AP_DATA26/plugins"; do
    mkdir -p "$dir"
    # Remove older plugin jars first (only inside AP_TEST_DIR).
    find "$dir" -maxdepth 1 -name "$AP_JAR_GLOB" -delete
    cp "$jar" "$dir"/
    echo "    -> $dir/$(basename "$jar")"
  done
}

cmd_up() {
  mark_log_since
  (cd "$AP_TEST_DIR" && docker compose up -d "$AP_SVC1214" "$AP_SVC26")
}

cmd_down() {
  (cd "$AP_TEST_DIR" && docker compose down "$AP_SVC1214" "$AP_SVC26")
}

cmd_restart() {
  mark_log_since
  (cd "$AP_TEST_DIR" && docker compose restart "$AP_SVC1214" "$AP_SVC26")
}

cmd_wait() {
  local container logs deadline
  for container in "$AP_C1214" "$AP_C26"; do
    echo "==> Waiting for '$container' to finish starting (timeout ${AP_WAIT_TIMEOUT}s)"
    deadline=$((SECONDS + AP_WAIT_TIMEOUT))
    while [ "$SECONDS" -lt "$deadline" ]; do
      # Capture logs first: `docker logs | grep -q` under pipefail can fail
      # spuriously when grep exits early and docker gets SIGPIPE.
      logs="$(docker_logs "$container")" || true
      if printf '%s\n' "$logs" | grep -q 'Done ('; then
        echo "    $container is up."
        break
      fi
      sleep 2
    done
    logs="$(docker_logs "$container")" || true
    if ! printf '%s\n' "$logs" | grep -q 'Done ('; then
      echo "TIMEOUT: $container did not log 'Done (' within ${AP_WAIT_TIMEOUT}s" >&2
      exit 1
    fi
  done
}

cmd_logs() {
  local target="${1:-both}"
  case "$target" in
    1214) filter_logs "$AP_C1214" ;;
    26)   filter_logs "$AP_C26" ;;
    both)
      echo "===== $AP_C1214 ====="
      filter_logs "$AP_C1214"
      echo "===== $AP_C26 ====="
      filter_logs "$AP_C26"
      ;;
    *)
      echo "usage: $0 logs [1214|26|both]" >&2
      exit 1
      ;;
  esac
}

cmd_rcon() {
  local target="${1:-}"
  shift || true
  if [ -z "$target" ] || [ "$#" -eq 0 ]; then
    echo "usage: $0 rcon <1214|26|both> <command...>" >&2
    exit 1
  fi
  local containers=()
  case "$target" in
    1214) containers=("$AP_C1214") ;;
    26)   containers=("$AP_C26") ;;
    both) containers=("$AP_C1214" "$AP_C26") ;;
    *)
      echo "usage: $0 rcon <1214|26|both> <command...>" >&2
      exit 1
      ;;
  esac
  local container
  for container in "${containers[@]}"; do
    echo "===== rcon -> $container ====="
    docker exec "$container" rcon-cli "$@"
  done
}

cmd_all() {
  cmd_build
  cmd_deploy
  cmd_restart
  cmd_wait
  cmd_logs both

  # Fail if either server log shows a plugin-related error. Checked on the
  # unfiltered logs: any 'Error occurred while enabling' line, or any
  # ERROR/Exception line mentioning Accident-Prone or com.storynook.
  local container logs bad=0
  for container in "$AP_C1214" "$AP_C26"; do
    logs="$(docker_logs "$container")" || true
    if printf '%s\n' "$logs" | grep -q 'Error occurred while enabling' \
        || printf '%s\n' "$logs" | grep -E 'ERROR|Exception' | grep -E 'Accident-Prone|com\.storynook' >/dev/null 2>&1; then
      echo "!! $container logged a plugin error (see above)." >&2
      bad=1
    fi
  done
  if [ "$bad" -ne 0 ]; then
    exit 1
  fi
  echo "==> all: OK"
}

usage() {
  # Print the whole comment block at the top of this file (from line 2 up to
  # the first line that does not start with '#'), stripping the leading '# '.
  awk 'NR == 1 { next } /^#/ { sub(/^# ?/, ""); print; next } { exit }' "${BASH_SOURCE[0]}"
}

# ------------------------------------------------------------------- main --
main() {
  local cmd="${1:-help}"
  shift || true
  case "$cmd" in
    build)   cmd_build "$@" ;;
    deploy)  cmd_deploy "$@" ;;
    up)      cmd_up "$@" ;;
    down)    cmd_down "$@" ;;
    restart) cmd_restart "$@" ;;
    wait)    cmd_wait "$@" ;;
    logs)    cmd_logs "$@" ;;
    rcon)    cmd_rcon "$@" ;;
    all)     cmd_all "$@" ;;
    help|-h|--help) usage ;;
    *)
      echo "Unknown subcommand: $cmd" >&2
      usage >&2
      exit 1
      ;;
  esac
}

main "$@"