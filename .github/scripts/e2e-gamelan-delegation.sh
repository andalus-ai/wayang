#!/usr/bin/env bash
# Proves a generated REMOTE GAMELAN release executes a parent agent, delegates
# to its child through the Wayang worker, and returns the child's result.
# Usage: e2e-gamelan-delegation.sh <generated remote GAMELAN project dir>
set -euo pipefail

REL_APP="$(cd "${1:?generated Gamelan release project}" && pwd)/target/quarkus-app"
HERE="$(cd "$(dirname "$0")" && pwd)"
WORK="$(mktemp -d)"
STORE="$WORK/gamelan"
mkdir -p "$STORE"
ENGINE_PORT="$(python3 -c 'import socket; s=socket.socket(); s.bind(("127.0.0.1",0)); print(s.getsockname()[1]); s.close()')"
LLM_PORT="$(python3 -c 'import socket; s=socket.socket(); s.bind(("127.0.0.1",0)); print(s.getsockname()[1]); s.close()')"
RELEASE_PORT="$(python3 -c 'import socket; s=socket.socket(); s.bind(("127.0.0.1",0)); print(s.getsockname()[1]); s.close()')"
ENGINE_PID=""
LLM_PID=""
RELEASE_PID=""

cleanup() {
  for pid in "$RELEASE_PID" "$LLM_PID" "$ENGINE_PID"; do
    if [ -n "$pid" ]; then
      kill "$pid" 2>/dev/null || true
      wait "$pid" 2>/dev/null || true
    fi
  done
  if [ "${KEEP_GAMELAN_E2E_LOGS:-false}" = "true" ]; then
    echo "E2E logs retained at $WORK"
  else
    rm -rf "$WORK"
  fi
}
trap cleanup EXIT

fail() {
  echo "FAIL: $*" >&2
  for name in engine llm release; do
    if [ -f "$WORK/$name.log" ]; then
      echo "--- $name log (last 100 lines)" >&2
      tail -100 "$WORK/$name.log" >&2
    fi
  done
  exit 1
}

wait_http() {
  local url="$1" pid="$2" name="$3"
  for _ in $(seq 1 120); do
    if curl --silent --fail "$url" >/dev/null 2>&1; then return 0; fi
    kill -0 "$pid" 2>/dev/null || fail "$name exited before readiness"
    sleep 1
  done
  fail "$name did not become ready at $url"
}

wait_executor() {
  local registry
  for _ in $(seq 1 90); do
    registry="$(curl --silent "http://127.0.0.1:$ENGINE_PORT/api/v1/executors?communicationType=GRPC" || true)"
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
    if (entry.get("executorType") == "wayang-agent"
            and str(entry.get("communicationType", "")).upper() == "GRPC"):
        sys.exit(0)
sys.exit(1)
' >/dev/null 2>&1; then
      echo "OBSERVED: Wayang agent executor registered over gRPC"
      return 0
    fi
    sleep 1
  done
  echo "Executor registry: $registry" >&2
  return 1
}

echo "== 1. Start a real Gamelan standalone engine with its remote gRPC server"
(
  cd "$WORK"
  exec env \
    GAMELAN_WORKFLOW_STORE_DIR="$STORE/workflow" \
    GAMELAN_AGENT_CONTEXT_DIR="$STORE/agent-context" \
    QUARKUS_GRPC_SERVER_ENABLE=true \
    QUARKUS_GRPC_SERVER_HOST=127.0.0.1 \
    QUARKUS_GRPC_SERVER_PORT="$ENGINE_PORT" \
    GAMELAN_GRPC_TASK_STREAM_DEFAULT_ENABLED=true \
    java -Dquarkus.http.host=127.0.0.1 \
      -Dquarkus.http.port="$ENGINE_PORT" \
      -jar "$GAMELAN_APP/quarkus-run.jar"
) >"$WORK/engine.log" 2>&1 &
ENGINE_PID=$!
wait_http "http://127.0.0.1:$ENGINE_PORT/api/v1/workflow-definitions" "$ENGINE_PID" engine

echo "== 2. Start a deterministic OpenAI-compatible model endpoint"
python3 "$HERE/fake-llm.py" "$LLM_PORT" >"$WORK/llm.log" 2>&1 &
LLM_PID=$!
for _ in $(seq 1 30); do
  if curl --silent --fail -X POST "http://127.0.0.1:$LLM_PORT/chat/completions" \
      -H 'content-type: application/json' -d '{"messages":[]}' >/dev/null 2>&1; then break; fi
  kill -0 "$LLM_PID" 2>/dev/null || fail "scripted model exited"
  sleep 1
done

echo "== 3. Start the generated remote release and wait for workflow deployment"
(
  cd "$WORK"
  exec env \
    WAYANG_BIND=127.0.0.1 \
    WAYANG_PORT="$RELEASE_PORT" \
    WAYANG_GAMELAN_ENDPOINT="http://127.0.0.1:$ENGINE_PORT" \
    WAYANG_GAMELAN_GRPC_HOST=127.0.0.1 \
    WAYANG_GAMELAN_GRPC_PORT="$ENGINE_PORT" \
    WAYANG_LLM_OLLAMA_URL="http://127.0.0.1:$LLM_PORT" \
    WAYANG_STATE_DIR="$WORK/wayang-state" \
    WAYANG_GAMELAN_DEPLOY_MINUTES=2 \
    java -Dquarkus.http.host=127.0.0.1 \
      -Dquarkus.http.port="$RELEASE_PORT" \
      -jar "$REL_APP/quarkus-run.jar"
) >"$WORK/release.log" 2>&1 &
RELEASE_PID=$!
wait_http "http://127.0.0.1:$RELEASE_PORT/healthz" "$RELEASE_PID" release
wait_http "http://127.0.0.1:$RELEASE_PORT/readyz" "$RELEASE_PID" release
wait_executor || fail "generated Wayang worker did not register with Gamelan"

echo "== 4. Trigger the generated process containing the parent agent task"
RUN_JSON="$(curl --silent --show-error --fail \
  -X POST "http://127.0.0.1:$RELEASE_PORT/v1/processes/ask-1/runs" \
  -H 'content-type: application/json' -d '{}')" || fail "could not start ask-1"
RUN_ID="$(printf '%s' "$RUN_JSON" | python3 -c 'import json,sys; d=json.load(sys.stdin); print(d.get("id") or d.get("runId") or "")')"
[ -n "$RUN_ID" ] || fail "process start returned no run id"
echo "OBSERVED: run id $RUN_ID"

echo "== 5. Require completion and the specialist's answer in the run result"
RUN_RESULT=""
for _ in $(seq 1 120); do
  RUN_RESULT="$(curl --silent --show-error "http://127.0.0.1:$RELEASE_PORT/v1/runs/$RUN_ID" || true)"
  if printf '%s' "$RUN_RESULT" | python3 -c '
import json, sys
try:
    run = json.load(sys.stdin)
except (json.JSONDecodeError, TypeError):
    sys.exit(1)
sys.exit(0 if str(run.get("status", "")).upper() in {"COMPLETED", "DONE"} else 1)
' >/dev/null 2>&1; then break; fi
  sleep 1
done

printf '%s' "$RUN_RESULT" | python3 -c '
import json, sys
run = json.load(sys.stdin)
status = str(run.get("status", "")).upper()
result = json.dumps(run, sort_keys=True)
if status not in {"COMPLETED", "DONE"}:
    raise SystemExit("delegation workflow did not complete: " + status + " " + result[:2000])
if "specialist says 42" not in result or "helper relays" not in result:
    raise SystemExit("completed workflow does not contain the child agent result: " + result[:3000])
print("PASS: generated remote Gamelan release completed parent-to-child agent delegation")
print(result[:3000])
' || fail "parent-to-child delegation was not proven by the generated release"

echo "RESULT: generated GAMELAN REMOTE artifact, real Gamelan HTTP/gRPC runtime, registered Wayang worker, and parent-to-child model/tool loop verified"
