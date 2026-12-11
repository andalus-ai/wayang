#!/usr/bin/env bash
# End to end: a generated GAMELAN release with the EMBEDDED engine, ONE process (docs/architecture/DEPLOYMENT-MODES.md, the `standalone` profile).
# Does it come up, does a run reach its user task, and does that run survive kill -9 and a restart on the same data directory?
# usage: e2e-gamelan-embedded.sh <generated release project dir (built)>
set -uo pipefail
REL_APP="$(cd "${1:?release project}" && pwd)/target/quarkus-app"
RPORT=8085; GPORT=3100
WORK="$(mktemp -d)"; DATA="$WORK/data"; mkdir -p "$DATA"
RPID=""
trap '[ -n "$RPID" ] && kill -9 "$RPID" 2>/dev/null; true' EXIT

start_release() {
  ( cd "$WORK" && exec env WAYANG_BIND=127.0.0.1 WAYANG_PORT="$RPORT" WAYANG_DATA_DIR="$DATA" WAYANG_STATE_DIR="$DATA/state" \
    WAYANG_GAMELAN_INTERNAL_PORT="$GPORT" java -jar "$REL_APP/quarkus-run.jar" >>"$WORK/release.log" 2>&1 ) &
  RPID=$!
  for _ in $(seq 1 120); do
    [ "$(curl -s -o /dev/null -w '%{http_code}' "http://127.0.0.1:$RPORT/healthz")" = 200 ] && return 0
    kill -0 "$RPID" 2>/dev/null || { RPID=""; return 1; }
    sleep 1
  done
  return 1
}
ready() { for _ in $(seq 1 ${1:-60}); do [ "$(curl -s -o /dev/null -w '%{http_code}' "http://127.0.0.1:$RPORT/readyz")" = 200 ] && return 0; sleep 1; done; return 1; }
logs() {
  echo "--- release log: errors (first of each kind)"
  grep -v "^\s*at " "$WORK/release.log" | grep -E "ERROR|Exception|Caused by|WARN" | awk '!s[substr($0,1,140)]++' | head -25 | cut -c1-500
  echo "--- release log: last non-stack lines"; grep -v "^\s*at \|^\s*\.\.\." "$WORK/release.log" | tail -15 | cut -c1-300
}
fail() { echo "FAIL: $*"; logs; exit 1; }
jget() { python3 -c 'import sys,json
d=json.load(sys.stdin)
for k in sys.argv[1:]:
    d=d.get(k) if isinstance(d,dict) else None
print("" if d is None else d)' "$@"; }
R() { curl -s -w '\n%{http_code}' "$@"; }

echo "== 1. the one process, data directory $DATA"
start_release || fail "the release did not start"
echo "  OBSERVED: up (healthz 200); processes: $(pgrep -fc quarkus-run.jar)"
echo "  OBSERVED: listening: $( (ss -ltnp 2>/dev/null || netstat -ltnp 2>/dev/null) | grep -E ":($RPORT|$GPORT)\b" | awk '{print $4}' | tr '\n' ' ')"
ready 90 || fail "not ready: the embedded engine did not deploy the workflows"
echo "  OBSERVED: readyz 200 (workflows deployed to the embedded engine)"
echo "== 2. start a run; it should reach the user task"
out=$(R -X POST "http://127.0.0.1:$RPORT/v1/processes/report/runs" -H 'content-type: application/json' -d '{}'); code=${out##*$'\n'}; body=${out%$'\n'*}
echo "  start run: HTTP $code $(echo "$body" | head -c 500)"
case "$code" in 2*) ;; *) fail "run refused";; esac
RUN=$(echo "$body" | jget id); [ -n "$RUN" ] || RUN=$(echo "$body" | jget runId)
echo "  run id: $RUN"
for _ in $(seq 1 30); do
  st=$(curl -s "http://127.0.0.1:$RPORT/v1/runs/$RUN"); s=$(echo "$st" | jget status)
  [ "$s" = WAITING ] || [ "$s" = waiting ] && break; sleep 1
done
echo "  OBSERVED: run after start: $(echo "$st" | head -c 600)"
case "$s" in WAITING|waiting) ;; *) fail "the run did not reach its user task (status: $s)";; esac
echo "== 3. kill -9, start again on the same data directory"
kill -9 "$RPID" 2>/dev/null; wait "$RPID" 2>/dev/null; RPID=""
echo "  OBSERVED: files under the data directory: $(find "$DATA" -type f | wc -l)"
start_release || fail "the release did not restart"
ready 90 && echo "  OBSERVED: ready again" || fail "not ready again after the restart"
st=$(curl -s "http://127.0.0.1:$RPORT/v1/runs/$RUN"); echo "  OBSERVED: run after restart: $(echo "$st" | head -c 600)"
echo "== 4. complete the waiting task"
TOKEN=$(echo "$st" | python3 -c 'import sys,json
d=json.load(sys.stdin); w=d.get("waiting") or []
print(w[0].get("token","") if w and isinstance(w[0],dict) else "")' 2>/dev/null)
echo "  task token: ${TOKEN:+present}"
[ -n "$TOKEN" ] || fail "no waiting task after restart: the run was lost or never reached the user task"
out=$(R -X POST "http://127.0.0.1:$RPORT/v1/tasks/$TOKEN/complete" -H 'content-type: application/json' -d '{}'); code=${out##*$'\n'}
echo "  complete: HTTP $code $(echo "${out%$'\n'*}" | head -c 300)"
for _ in $(seq 1 30); do s=$(curl -s "http://127.0.0.1:$RPORT/v1/runs/$RUN" | jget status); case "$s" in COMPLETED|completed|DONE) break;; esac; sleep 1; done
echo "  OBSERVED: final status: $s"
case "$s" in COMPLETED|completed|DONE) echo "RESULT: one process; the run survived kill -9 and completed";; *) fail "run did not complete (status: $s)";; esac
