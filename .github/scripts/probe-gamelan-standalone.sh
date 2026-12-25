#!/usr/bin/env bash
# Probe: does Gamelan's standalone runtime keep a waiting run across a kill -9 and a restart, with no infrastructure but a directory?
# It is a probe, not a contract: hard failures are only "did not start", "request refused" and "run lost after restart".
# Everything else it sees is printed as OBSERVED so the design decision rests on what the runtime really does.
# usage: probe-gamelan-standalone.sh <path to gamelan-runtime-standalone/target/quarkus-app>
set -uo pipefail
APP="$(cd "${1:?path to quarkus-app}" && pwd)"
PORT="${PROBE_PORT:-3100}"
BASE="http://127.0.0.1:$PORT"
WORK="$(mktemp -d)"
STORE="$WORK/store"; mkdir -p "$STORE"
PID=""
trap '[ -n "$PID" ] && kill -9 "$PID" 2>/dev/null; true' EXIT

EXTRA_ENV=()
start() {
  ( cd "$WORK" && \
    exec env ${EXTRA_ENV[@]+"${EXTRA_ENV[@]}"} GAMELAN_WORKFLOW_STORE_DIR="$STORE/workflow" GAMELAN_AGENT_CONTEXT_DIR="$STORE/agent-context" \
    GAMELAN_ORCHESTRATOR_NO_EXECUTOR_POLICY=wait \
    java -Dquarkus.http.host=127.0.0.1 -Dquarkus.http.port="$PORT" -jar "$APP/quarkus-run.jar" >>"$WORK/gamelan.log" 2>&1 ) &
  PID=$!
  for _ in $(seq 1 120); do
    if [ "$(curl -s -o /dev/null -w '%{http_code}' "$BASE/api/v1/workflow-definitions")" = 200 ]; then echo "  up (restart=$1) pid=$PID"; return 0; fi
    kill -0 "$PID" 2>/dev/null || { PID=""; return 1; }
    sleep 1
  done
  kill -9 "$PID" 2>/dev/null; wait "$PID" 2>/dev/null; PID=""
  return 1
}
fail() {
  echo "FAIL: $*"
  echo "--- errors in the runtime log (first of each kind)"
  grep -v "Unrecognized configuration property" "$WORK/gamelan.log" | grep -E "ERROR|Exception|Caused by|WARN.*(fail|Fail)" | awk '!seen[substr($0,1,140)]++' | head -25 | cut -c1-700
  echo "--- last log lines"
  grep -v "Unrecognized configuration property" "$WORK/gamelan.log" | tail -15 | cut -c1-300
  exit 1
}
jget() { python3 -c 'import sys,json
d=json.load(sys.stdin)
for k in sys.argv[1:]:
    d=d.get(k) if isinstance(d,dict) else None
print("" if d is None else d)' "$@"; }

IDS=(GAMELAN_ENGINE_ID=probe-engine GAMELAN_RECOVERY_LEASE_OWNER_ID=probe-owner
     GAMELAN_WORKFLOW_WAKEUP_DEAD_LETTER_AUDIT_RETENTION_LEASE_OWNER_ID=probe-owner GAMELAN_WORKFLOW_WAKEUP_OUTBOX_OWNER_ID=probe-owner)
reason() {
  local f; f="$(grep -v "Unrecognized configuration property" "$WORK/gamelan.log")"
  local hits; hits="$(echo "$f" | grep -E "startup validation failed|Failed to load config|ERROR|Caused by" | awk '!seen[substr($0,1,160)]++' | head -5 | cut -c1-1200)"
  if [ -n "$hits" ]; then echo "$hits" | sed 's/^/    /'; else echo "    (no error line; last log lines)"; echo "$f" | tail -8 | cut -c1-300 | sed 's/^/    /'; fi
}
echo "== 1. start (store: $STORE), trying progressively more explicit settings"
STARTED=""
echo "  (a Redis is reachable on 6379 in this job: $(timeout 2 bash -c 'exec 3<>/dev/tcp/127.0.0.1/6379' 2>/dev/null && echo yes || echo no))"
for attempt in "defaults:" "explicit ids:IDS" "explicit ids + contract=standalone:IDS,CONTRACT=standalone" "explicit ids + contract=none:IDS,CONTRACT=none" "explicit ids + contract=none + recovery lease off:IDS,CONTRACT=none,NOLEASE"; do
  name="${attempt%%:*}"; spec="${attempt#*:}"
  EXTRA_ENV=()
  case "$spec" in *IDS*) EXTRA_ENV+=("${IDS[@]}");; esac
  case "$spec" in *CONTRACT=*) c="${spec##*CONTRACT=}"; EXTRA_ENV+=("GAMELAN_RUNTIME_CAPABILITIES_CONTRACT=${c%%,*}");; esac
  case "$spec" in *NOLEASE*) EXTRA_ENV+=("GAMELAN_RECOVERY_DISTRIBUTED_LEASE_ENABLED=false");; esac
  : > "$WORK/gamelan.log"
  if start 0; then STARTED="$name"; echo "  OBSERVED: starts with: $name"; break; fi
  echo "  OBSERVED: does NOT start with: $name"; reason
done
[ -n "$STARTED" ] || { echo "FAIL: no combination started"; exit 1; }
echo "== 2. register a definition with one task no executor will pick up"
DEF='{"name":"probe-wait","version":"1.0.0","description":"probe","nodes":[{"id":"wait-here","name":"wait here","type":"TASK","executorType":"probe-executor-that-does-not-exist","dependsOn":[],"critical":true}]}'
code=$(curl -s -o "$WORK/def.json" -w '%{http_code}' -H 'content-type: application/json' -d "$DEF" "$BASE/api/v1/workflow-definitions")
echo "  create definition: HTTP $code $(head -c 300 "$WORK/def.json")"
case "$code" in 2*) ;; *) fail "definition refused";; esac
DEF_ID=$(jget id < "$WORK/def.json"); echo "  definition id: $DEF_ID"
[ -n "$DEF_ID" ] || fail "no definition id in response"

echo "== 3. create a run (autoStart) and ask to start it again"
code=$(curl -s -o "$WORK/run.json" -w '%{http_code}' -H 'content-type: application/json' -d "{\"workflowId\":\"$DEF_ID\",\"workflowVersion\":\"1.0.0\",\"inputs\":{\"probe\":\"1\"},\"autoStart\":true}" "$BASE/api/v1/workflow-runs")
echo "  create run: HTTP $code $(head -c 300 "$WORK/run.json")"
case "$code" in 2*) ;; *) fail "run refused";; esac
RUN_ID=$(jget runId < "$WORK/run.json"); [ -n "$RUN_ID" ] || fail "no run id"
code=$(curl -s -o "$WORK/start.json" -w '%{http_code}' -X POST "$BASE/api/v1/workflow-runs/$RUN_ID/start")
echo "  start run: HTTP $code $(head -c 300 "$WORK/start.json")"
sleep 3
BEFORE=$(curl -s "$BASE/api/v1/workflow-runs/$RUN_ID")
echo "  OBSERVED before kill: status=$(echo "$BEFORE" | jget status) path=$(echo "$BEFORE" | jget executionPath)"

echo "== 4. kill -9 and restart on the same directory"
kill -9 "$PID"; wait "$PID" 2>/dev/null; PID=""
find "$STORE" -type f | head -20 | sed 's/^/  on disk: /'
start 1 || { echo "FAIL: does not start again on the same directory"; grep -v "Unrecognized configuration property" "$WORK/gamelan.log" | tail -40 | cut -c1-240; exit 1; }

echo "== 5. after restart"
code=$(curl -s -o "$WORK/after.json" -w '%{http_code}' "$BASE/api/v1/workflow-runs/$RUN_ID")
echo "  get run: HTTP $code $(head -c 300 "$WORK/after.json")"
[ "$code" = 200 ] || fail "run lost after restart"
echo "  OBSERVED after restart: status=$(jget status < "$WORK/after.json")"
code=$(curl -s -o /dev/null -w '%{http_code}' "$BASE/api/v1/workflow-definitions/$DEF_ID")
echo "  OBSERVED definition after restart: HTTP $code"
echo "  OBSERVED history: $(curl -s "$BASE/api/v1/workflow-runs/$RUN_ID/history" | head -c 300)"
echo "  OBSERVED snapshot: $(curl -s "$BASE/api/v1/workflow-runs/$RUN_ID/snapshot" | head -c 300)"

echo "== 6. a change after restart still works: cancel"
code=$(curl -s -o "$WORK/cancel.json" -w '%{http_code}' -X POST -H 'content-type: application/json' -d '{}' "$BASE/api/v1/workflow-runs/$RUN_ID/cancel")
echo "  cancel: HTTP $code $(head -c 200 "$WORK/cancel.json")"
sleep 1
echo "  OBSERVED after cancel: status=$(curl -s "$BASE/api/v1/workflow-runs/$RUN_ID" | jget status)"

echo "== 7. what is listening"
(ss -ltnp 2>/dev/null || netstat -ltnp 2>/dev/null) | grep java | sed 's/^/  /'
echo "PROBE DONE"
