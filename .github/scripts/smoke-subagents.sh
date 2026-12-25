#!/usr/bin/env bash
# Builds the generated sub-agent release with Maven (unless APP_CMD is set), starts it with `serve` next to a scripted model and checks that
# the parent agent really calls its sub-agent. Usage: smoke-subagents.sh PROJECT_DIR
# APP_CMD overrides how the release is started (for trying this script without a Maven build); default: java -jar PROJECT_DIR/target/app.jar
set -euo pipefail
dir=$1
here=$(cd "$(dirname "$0")" && pwd)
if [ -z "${APP_CMD:-}" ]; then
  mvn -B -q -f "$dir/pom.xml" package
  APP_CMD="java -jar $dir/target/app.jar"
fi
free_port() { python3 -c 'import socket; s=socket.socket(); s.bind(("127.0.0.1",0)); print(s.getsockname()[1]); s.close()'; }
llm_port=$(free_port)
app_port=$(free_port)
state=$(mktemp -d)
log=$(mktemp)
pids=()
cleanup() { for p in "${pids[@]}"; do kill "$p" 2>/dev/null || true; done; }
trap cleanup EXIT

python3 "$here/fake-llm.py" "$llm_port" &
pids+=($!)
WAYANG_BIND=127.0.0.1 WAYANG_PORT=$app_port WAYANG_STATE_DIR=$state WAYANG_LLM_OLLAMA_URL="http://127.0.0.1:$llm_port" $APP_CMD serve >"$log" 2>&1 &
pids+=($!)

up=
for _ in $(seq 1 120); do
  if curl -fsS "http://127.0.0.1:$app_port/healthz" >/dev/null 2>&1; then up=1; break; fi
  kill -0 "${pids[1]}" 2>/dev/null || { echo "the release exited early:"; cat "$log"; exit 1; }
  sleep 0.5
done
[ -n "$up" ] || { echo "the release did not come up:"; cat "$log"; exit 1; }

reply=$(curl -fsS -X POST "http://127.0.0.1:$app_port/v1/agents/helper/chat" -H 'Content-Type: application/json' -d '{"message":"hi"}') \
  || { echo "chat failed:"; cat "$log"; exit 1; }
echo "subagents: $reply"
echo "$reply" | grep -q 'helper relays:' && echo "$reply" | grep -q 'specialist says 42' \
  || { echo "the parent agent did not relay its sub-agent's answer"; cat "$log"; exit 1; }
