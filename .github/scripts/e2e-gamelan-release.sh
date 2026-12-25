#!/usr/bin/env bash
# End to end: a generated GAMELAN release next to Gamelan's standalone runtime, the shape of the `standalone` deployment profile
# (docs/architecture/DEPLOYMENT-MODES.md). Does the release come up against a real Gamelan, does a run reach its user task through Gamelan,
# and does that run survive kill -9 of BOTH processes and a restart on the same directory?
# Hard failures are the steps the profile cannot do without; everything else is printed as OBSERVED.
# usage: e2e-gamelan-release.sh <gamelan-runtime-standalone/target/quarkus-app> <generated release project dir (built)>
set -uo pipefail
GAMELAN_APP="$(cd "${1:?gamelan quarkus-app}" && pwd)"
REL_APP="$(cd "${2:?release project}" && pwd)/target/quarkus-app"
# Quarkus 4 serves gRPC from the HTTP server (no separate listener): the release dials the HTTP port
GPORT=3100; GGRPC=3100; RPORT=8085
WORK="$(mktemp -d)"; STORE="$WORK/gamelan"; mkdir -p "$STORE"
GPID=""; RPID=""
trap '[ -n "$GPID" ] && kill -9 "$GPID" 2>/dev/null; [ -n "$RPID" ] && kill -9 "$RPID" 2>/dev/null; true' EXIT

start_gamelan() {
  # The default standalone artifact is embedded-only. The remote-grpc Maven profile
  # adds the gRPC server extension; bind it to the exact port consumed by the release.
  ( cd "$WORK" && exec env GAMELAN_WORKFLOW_STORE_DIR="$STORE/workflow" GAMELAN_AGENT_CONTEXT_DIR="$STORE/agent-context" \
    QUARKUS_GRPC_SERVER_ENABLE=${GRPC_ON:-true} QUARKUS_GRPC_SERVER_HOST=127.0.0.1 QUARKUS_GRPC_SERVER_PORT="$GGRPC" \
    GAMELAN_GRPC_TASK_STREAM_DEFAULT_ENABLED=${GRPC_ON:-true} \
    java -Dquarkus.http.host=127.0.0.1 -Dquarkus.http.port="$GPORT" -jar "$GAMELAN_APP/quarkus-run.jar" >>"$WORK/gamelan.log" 2>&1 ) &
  GPID=$!
  for _ in $(seq 1 120); do
    if [ "$(curl -s -o /dev/null -w '%{http_code}' "http://127.0.0.1:$GPORT/api/v1/workflow-definitions")" = 200 ]; then
      # HTTP readiness alone is insufficient: a remote executor must be able to
      # establish its gRPC channel before the release starts deploying workflows.
      if (echo >"/dev/tcp/127.0.0.1/$GGRPC") >/dev/null 2>&1; then return 0; fi
    fi
    kill -0 "$GPID" 2>/dev/null || { GPID=""; return 1; }
    sleep 1
  done
  return 1
}
start_release() {
  ( cd "$WORK" && exec env WAYANG_BIND=127.0.0.1 WAYANG_PORT="$RPORT" WAYANG_GAMELAN_ENDPOINT="http://127.0.0.1:$GPORT" \
    WAYANG_GAMELAN_GRPC_HOST=127.0.0.1 WAYANG_GAMELAN_GRPC_PORT="$GGRPC" \
    java -Dquarkus.http.host=127.0.0.1 -Dquarkus.http.port=8086 -jar "$REL_APP/quarkus-run.jar" >>"$WORK/release.log" 2>&1 ) &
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
  for f in gamelan release; do
    echo "--- $f log: errors (first of each kind)"
    grep -v "Unrecognized configuration property\|NetworkClient\|:4317\|^\s*at " "$WORK/$f.log" | grep -E "ERROR|Exception|Caused by|WARN" | awk '!s[substr($0,1,140)]++' | head -${2:-15} | cut -c1-500
    echo "--- $f log: last non-stack lines"; grep -v "Unrecognized configuration property\|NetworkClient\|:4317\|^\s*at \|^\s*\.\.\." "$WORK/$f.log" | tail -${3:-8} | cut -c1-300
  done
}
fail() {
  echo "FAIL: $*"; logs
  echo "--- gamelan log: grpc, listen and start lines"; grep -i "grpc\|listening\|started in\|Profile\|Installed features" "$WORK/gamelan.log" 2>/dev/null | head -20 | cut -c1-300
  echo "--- gamelan log: size and first lines"; wc -l "$WORK/gamelan.log" 2>/dev/null; head -12 "$WORK/gamelan.log" 2>/dev/null | cut -c1-240
  echo "--- listeners"; (ss -ltn 2>/dev/null || netstat -ltn 2>/dev/null) | grep -E ":310[01]|:808[56]" || echo "(none of 3100, 3101, 8085, 8086)"
  exit 1
}
jget() { python3 -c 'import sys,json
d=json.load(sys.stdin)
for k in sys.argv[1:]:
    d=d.get(k) if isinstance(d,dict) else None
print("" if d is None else d)' "$@"; }
R() { curl -s -w '\n%{http_code}' "$@"; }

# A listening HTTP/2 socket is not proof that a remote worker joined the
# executor registry. Require a Wayang gRPC stream registration before running
# the workflow, and again after the process-restart scenario.
wait_for_wayang_executor_registration() {
  for _ in $(seq 1 90); do
    registry=$(curl -fsS "http://127.0.0.1:$GPORT/api/v1/executors?communicationType=GRPC" 2>/dev/null || true)
    if printf '%s' "$registry" | python3 -c '
import json, sys
try:
    entries = json.load(sys.stdin)
except (json.JSONDecodeError, TypeError):
    sys.exit(1)
if not isinstance(entries, list):
    sys.exit(1)
for entry in entries:
    if not isinstance(entry, dict):
        continue
    metadata = entry.get("metadata") or {}
    if (str(entry.get("communicationType", "")).upper() == "GRPC"
            and metadata.get("gamelan.grpc.delivery") == "stream"
            and metadata.get("gamelan.task.delivery") == "stream"):
        print(entry.get("executorType", "unknown"))
        sys.exit(0)
sys.exit(1)
' >"$WORK/registered-executor-types"; then
      echo "  OBSERVED: registered Wayang gRPC stream executors: $(tr '\n' ' ' <"$WORK/registered-executor-types")"
      return 0
    fi
    sleep 1
  done
  echo "  registry response: $(curl -s "http://127.0.0.1:$GPORT/api/v1/executors" | head -c 1000)"
  return 1
}

echo "== 1. Gamelan standalone, defaults, directory store: $STORE"
start_gamelan || fail "Gamelan did not start"
echo "  OBSERVED: gamelan up; listening: $( (ss -ltnp 2>/dev/null || netstat -ltnp 2>/dev/null) | grep -E ':310[01]\b' | awk '{print $4}' | tr '\n' ' ')"
echo "== 2. the generated release against it"
start_release || fail "the release did not start"
echo "  OBSERVED: release process up (healthz 200)"
if ready 90; then echo "  OBSERVED: readyz 200 (workflows deployed to Gamelan)"; else echo "  OBSERVED: readyz never 200"; fail "release not ready: it did not deploy its workflows to Gamelan"; fi
wait_for_wayang_executor_registration || fail "Wayang remote executors did not register with Gamelan over gRPC"
echo "  OBSERVED: gamelan definitions: $(curl -s "http://127.0.0.1:$GPORT/api/v1/workflow-definitions" | head -c 400)"
echo "== 3. start a run; it should reach the user task through Gamelan"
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
echo "== 4. kill -9 both processes, start both again on the same directory"
kill -9 "$RPID" "$GPID" 2>/dev/null; wait "$RPID" "$GPID" 2>/dev/null; RPID=""; GPID=""
start_gamelan || fail "Gamelan did not restart"
start_release || fail "the release did not restart"
ready 90 && echo "  OBSERVED: ready again" || fail "release did not become ready after restart"
wait_for_wayang_executor_registration || fail "Wayang remote executors did not re-register after restart"
st=$(curl -s "http://127.0.0.1:$RPORT/v1/runs/$RUN"); echo "  OBSERVED: run after restart: $(echo "$st" | head -c 600)"
echo "  OBSERVED: gamelan runs after restart: $(curl -s "http://127.0.0.1:$GPORT/api/v1/workflow-runs" | head -c 500)"
echo "== 5. complete the waiting task"
TOKEN=$(echo "$st" | python3 -c 'import sys,json
d=json.load(sys.stdin); w=d.get("waiting") or []
print(w[0].get("token","") if w and isinstance(w[0],dict) else "")' 2>/dev/null)
echo "  task token: ${TOKEN:+present}"
[ -n "$TOKEN" ] || fail "no waiting task after restart: the run was lost or never reached the user task"
out=$(R -X POST "http://127.0.0.1:$RPORT/v1/tasks/$TOKEN/complete" -H 'content-type: application/json' -d '{}'); code=${out##*$'\n'}
echo "  complete: HTTP $code $(echo "${out%$'\n'*}" | head -c 300)"
for _ in $(seq 1 30); do s=$(curl -s "http://127.0.0.1:$RPORT/v1/runs/$RUN" | jget status); case "$s" in COMPLETED|completed|DONE) break;; esac; sleep 1; done
echo "  OBSERVED: final status: $s"
case "$s" in COMPLETED|completed|DONE) echo "RESULT: the run survived kill -9 of the release and Gamelan, and completed";; *) fail "run did not complete (status: $s)";; esac
