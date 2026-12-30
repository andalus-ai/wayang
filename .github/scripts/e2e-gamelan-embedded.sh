#!/usr/bin/env bash
# End to end: a generated GAMELAN release with the EMBEDDED engine, ONE process (docs/architecture/DEPLOYMENT-MODES.md, the `standalone` profile).
# Does it come up, does a run reach its user task, and does that run survive kill -9 and a restart on the same data directory
# (and, at the end, a stop, archive, wipe and restore: the backup of docs/RUNBOOK-STANDALONE.md)?
# usage: [WAIT_MODE=redispatch|native] e2e-gamelan-embedded.sh <generated release project dir (built)>
set -uo pipefail
REL_APP="$(cd "${1:?release project}" && pwd)/target/quarkus-app"
RPORT=8085; GPORT=3100
WORK="$(mktemp -d)"; DATA="$WORK/data"; mkdir -p "$DATA"
RPID=""; APIKEY=""; EXTRA_ENV=""; OPID=""
trap '[ -n "$RPID" ] && kill -9 "$RPID" 2>/dev/null; [ -n "$OPID" ] && kill "$OPID" 2>/dev/null; true' EXIT

start_release() {
  ( cd "$WORK" && exec env WAYANG_BIND=127.0.0.1 WAYANG_PORT="$RPORT" WAYANG_DATA_DIR="$DATA" WAYANG_STATE_DIR="$DATA/state" \
    WAYANG_GAMELAN_INTERNAL_PORT="$GPORT" WAYANG_WAIT_DURABILITY="${WAIT_MODE:-redispatch}" ${APIKEY:+WAYANG_API_KEY=$APIKEY} GAMELAN_TENANT_DEFAULT_ID=release ${EXTRA_ENV:-} java -jar "$REL_APP/quarkus-run.jar" >>"$WORK/release.log" 2>&1 ) &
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
# The engine's own record of the run (its REST API listens on loopback only and answers for its default tenant, so that is set to the
# release's tenant). It lists a NodeScheduled event for every attempt of a node, so it shows whether the waiting node ran again.
node_events() {
  curl -s "http://127.0.0.1:$GPORT/api/v1/workflow-runs/$RUN/history" \
    | jq -c '[.events[]? | select(.metadata.nodeId=="approve") | (.metadata.domainEventType + "#" + ((.metadata.attempt // 0)|tostring))]' 2>/dev/null
}
gam() { echo "  ENGINE ($1): events of the waiting node 'approve': $(node_events)"; }

echo "== 1. the one process, data directory $DATA, wait mode ${WAIT_MODE:-redispatch}"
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
# the person's ticket token before the crash: with WAYANG_STATE_DIR set it must be the same one afterwards
TOKEN0=$(echo "$st" | python3 -c 'import sys,json
d=json.load(sys.stdin); w=d.get("waiting") or []
print(w[0].get("token","") if w and isinstance(w[0],dict) else "")' 2>/dev/null)
echo "  OBSERVED: ticket before the crash: ${TOKEN0:+present}${TOKEN0:-none}"
gam "before the crash"
echo "== 3. kill -9, start again on the same data directory"
kill -9 "$RPID" 2>/dev/null; wait "$RPID" 2>/dev/null; RPID=""
echo "  OBSERVED: files under the data directory: $(find "$DATA" -type f | wc -l)"
start_release || fail "the release did not restart"
ready 90 && echo "  OBSERVED: ready again" || fail "not ready again after the restart"
gam "right after the restart"
st=$(curl -s "http://127.0.0.1:$RPORT/v1/runs/$RUN"); echo "  OBSERVED: run after restart: $(echo "$st" | head -c 600)"
# The parked wait lived in the old process, so the task has to be handed out again by the engine's recovery. Give it time, and say how long it took.
if [ "${WAIT_MODE:-redispatch}" = native ]; then
  # native: the engine kept the wait and the files kept the ticket, so the node must NOT have run again after the restart
  echo "  OBSERVED: wait files: $(ls "$DATA/state" 2>/dev/null | tr '\n' ' ')"
  echo "  OBSERVED: recovery lines in the log after the restart:"; grep -i "hand.back\|interrupted\|EXECUTOR_INTERRUPTED" "$WORK/release.log" | tail -5 | cut -c1-240
fi
echo "== 4. complete the waiting task (waiting up to ${RECOVERY_WAIT:-150}s for the engine to hand it out again)"
TOKEN=""; T0=$SECONDS
while [ $((SECONDS - T0)) -lt "${RECOVERY_WAIT:-150}" ]; do
  st=$(curl -s "http://127.0.0.1:$RPORT/v1/runs/$RUN")
  TOKEN=$(echo "$st" | python3 -c 'import sys,json
d=json.load(sys.stdin); w=d.get("waiting") or []
print(w[0].get("token","") if w and isinstance(w[0],dict) else "")' 2>/dev/null)
  [ -n "$TOKEN" ] && break
  sleep 3
done
echo "  OBSERVED: waiting task back after $((SECONDS - T0))s: ${TOKEN:+yes}${TOKEN:-no}; run: $(echo "$st" | head -c 400)"
if [ -z "$TOKEN" ]; then
  echo "--- release log after the restart: recovery, redelivery, retries"
  grep -i "recover\|redeliver\|re-dispatch\|redispatch\|lease\|stale\|orphan\|retry" "$WORK/release.log" | grep -v "distributed-lease\|Unrecognized configuration" | tail -15 | cut -c1-300
  fail "no waiting task after restart: the run was lost, or the engine did not hand its task out again"
fi
if [ -n "$TOKEN0" ] && [ "$TOKEN" != "$TOKEN0" ]; then
  fail "the ticket came back with a different token (tickets are kept in WAYANG_STATE_DIR, so the same ticket should return)"
fi
echo "  OBSERVED: same ticket and token as before the crash: ${TOKEN0:+yes}${TOKEN0:-n/a}"
# With a durable registry the ticket is listed as soon as the release is up, but with redispatch the node has to run again before the task can be
# completed, so an early completion is answered 409 (Retry-After) for a while. Retry until it is accepted and say how long that took.
# A ticket that the files kept is never "unknown": while its node is being restored the answer is 409 with Retry-After, afterwards 2xx. A 404 or a 5xx
# on any attempt means the restore window is broken (the 409 itself is not forced: the node is often back before the first attempt).
T1=$SECONDS; tries=0; codes=""
while :; do
  out=$(R -D "$WORK/complete.hdr" -X POST "http://127.0.0.1:$RPORT/v1/tasks/$TOKEN/complete" -H 'content-type: application/json' -d '{}'); code=${out##*$'\n'}; tries=$((tries+1))
  case " $codes " in *" $code "*) ;; *) codes="$codes $code";; esac
  case "$code" in
    2*) ;;
    409) grep -qi '^retry-after: *[0-9]' "$WORK/complete.hdr" || fail "the restore answer (409) has no Retry-After header";;
    *) fail "completing a ticket that survived the restart answered HTTP $code (expected 200, or 409 with Retry-After while its node is restored)";;
  esac
  case "$code" in 2*) break;; esac
  [ $((SECONDS - T1)) -ge "${RECOVERY_WAIT:-150}" ] && break
  sleep 2
done
echo "  complete: HTTP $code after $((SECONDS - T1))s and $tries attempt(s) (codes seen:$codes) $(echo "${out%$'\n'*}" | head -c 300)"
for _ in $(seq 1 30); do s=$(curl -s "http://127.0.0.1:$RPORT/v1/runs/$RUN" | jget status); case "$s" in COMPLETED|completed|DONE) break;; esac; sleep 1; done
echo "  OBSERVED: final status: $s"
gam "at the end"
SCHEDULED=$(curl -s "http://127.0.0.1:$GPORT/api/v1/workflow-runs/$RUN/history" | jq '[.events[]? | select(.metadata.nodeId=="approve" and .metadata.domainEventType=="NodeScheduled")] | length' 2>/dev/null)
echo "  OBSERVED: the waiting node was scheduled $SCHEDULED time(s) in total"
if [ "${WAIT_MODE:-redispatch}" = native ]; then
  [ "$SCHEDULED" = 1 ] || fail "native: the waiting node was scheduled $SCHEDULED times; it must not run again after the restart"
  echo "  OK: native did not run the waiting node again"
fi
case "$s" in COMPLETED|completed|DONE) ;; *) fail "run did not complete (status: $s)";; esac
if [ "${WAIT_MODE:-redispatch}" = native ]; then
  # native: a user task with a time limit (process `expiring`, task `wait`, timeout PT20S) must stop waiting when the limit passes:
  # the engine's recovery sweep fails the node (it has no retries) and logs that the wait deadline expired, the run fails, and the ticket is dropped from the run's waiting list
  echo "== 5. native: a wait with a time limit expires (limit PT20S, the engine's recovery sweep runs about every 30s)"
  out=$(R -X POST "http://127.0.0.1:$RPORT/v1/processes/expiring/runs" -H 'content-type: application/json' -d '{}'); code=${out##*$'\n'}; body=${out%$'\n'*}
  case "$code" in 2*) ;; *) fail "expiring run refused: HTTP $code $(echo "$body" | head -c 300)";; esac
  RUN2=$(echo "$body" | jget id); [ -n "$RUN2" ] || RUN2=$(echo "$body" | jget runId)
  for _ in $(seq 1 30); do
    st=$(curl -s "http://127.0.0.1:$RPORT/v1/runs/$RUN2"); s2=$(echo "$st" | jget status)
    [ "$s2" = WAITING ] || [ "$s2" = waiting ] && break; sleep 1
  done
  echo "  OBSERVED: expiring run $RUN2 after start: $(echo "$st" | head -c 400)"
  case "$s2" in WAITING|waiting) ;; *) fail "the expiring run did not reach its user task (status: $s2)";; esac
  T2=$SECONDS; s2=""; left=""
  while [ $((SECONDS - T2)) -lt "${EXPIRY_WAIT:-150}" ]; do
    st=$(curl -s "http://127.0.0.1:$RPORT/v1/runs/$RUN2"); s2=$(echo "$st" | jget status)
    left=$(echo "$st" | python3 -c 'import sys,json
print(len(json.load(sys.stdin).get("waiting") or []))' 2>/dev/null)
    case "$s2" in FAILED|failed) break;; esac
    sleep 3
  done
  echo "  OBSERVED: after $((SECONDS - T2))s the expiring run is: $s2, tickets still listed: ${left:-?}"
  HIST=$(curl -s "http://127.0.0.1:$GPORT/api/v1/workflow-runs/$RUN2/history")
  # the recovery sweep saves the run without writing history events, so the history does not show the expiry; the engine logs it
  EXPIRED_LOG=$(grep -c "Node wait deadline expired.*$RUN2" "$WORK/release.log" 2>/dev/null)
  echo "  ENGINE: log lines 'Node wait deadline expired' for this run: ${EXPIRED_LOG:-0}"
  echo "  ENGINE: events of node 'wait': $(echo "$HIST" | jq -c '[.events[]? | select(.metadata.nodeId=="wait") | (.metadata.domainEventType + "#" + ((.metadata.attempt // 0)|tostring))]' 2>/dev/null)"
  case "$s2" in FAILED|failed) ;; *)
    echo "--- the engine's own record of the expiring run (a persisted wait deadline shows here if one was set)"
    curl -s "http://127.0.0.1:$GPORT/api/v1/workflow-runs/$RUN2" | head -c 2500; echo
    echo "--- the engine's stored definitions: name and compensation policy"
    curl -s "http://127.0.0.1:$GPORT/api/v1/workflow-definitions" | jq -c '(if type=="array" then . else (.items // .definitions // [.]) end)[]? | {name, version, compensationPolicy, compensationEnabled}' 2>/dev/null | head -c 2500; echo
    echo "--- the run once more, a minute later"; sleep 30
    curl -s "http://127.0.0.1:$GPORT/api/v1/workflow-runs/$RUN2" | jq -c '{status, errorMessage, completedAt, nodesExecuted}' 2>/dev/null
    echo "--- every history event of the expiring run (type, node, attempt)"
    curl -s "http://127.0.0.1:$GPORT/api/v1/workflow-runs/$RUN2/history" | jq -c '[.events[]? | [.eventType // .type, .metadata.domainEventType, .metadata.nodeId, .metadata.attempt, .occurredAt // .timestamp]]' 2>/dev/null | head -c 3000; echo
    echo "--- release log: every line naming the expiring run"
    grep "$RUN2" "$WORK/release.log" | awk '!s[substr($0,1,200)]++' | tail -25 | cut -c1-360
    echo "--- release log: recovery sweep, lease and wait lines"
    grep -i "recovery\|sweep\|lease\|wait.*timeout\|NODE_WAIT\|deadline" "$WORK/release.log" | grep -v "Unrecognized configuration" | awk '!s[substr($0,1,160)]++' | tail -25 | cut -c1-320;;
  esac
  case "$s2" in FAILED|failed) ;; *) fail "the wait did not expire: the run is still $s2 after ${EXPIRY_WAIT:-150}s (does the engine's recovery sweep run in the embedded engine?)";; esac
  [ "${EXPIRED_LOG:-0}" -ge 1 ] || fail "the run failed but the engine did not log that the wait deadline expired (failed for another reason?)"
  [ "${left:-1}" = 0 ] || fail "the run failed but its ticket is still listed (Wayang's sweep did not drop it)"
  echo "  OK: the wait deadline expired, the run failed and its ticket is gone"
fi

# ---- the armour: graceful shutdown, then the same data directory behind an API key (OpenAPI, metrics, JSON logs; docs/RELEASE.md)
echo "== armour: SIGTERM drains and exits, then the release comes back behind an API key"
DRAINED0=$(grep -cE '"msg": ?"drained"' "$WORK/release.log" 2>/dev/null)
kill -TERM "$RPID" 2>/dev/null
for _ in $(seq 1 40); do kill -0 "$RPID" 2>/dev/null || break; sleep 1; done
kill -0 "$RPID" 2>/dev/null && fail "SIGTERM did not stop the release within 40 s"
RPID=""
DRAINED1=$(grep -cE '"msg": ?"drained"' "$WORK/release.log" 2>/dev/null)
echo "  OBSERVED: the process exited on SIGTERM; 'drained' log lines before/after: ${DRAINED0:-0}/${DRAINED1:-0}"
[ "${DRAINED1:-0}" -gt "${DRAINED0:-0}" ] || fail "the release stopped but did not log that it drained"
APIKEY="e2e-$(head -c 12 /dev/urandom | od -An -tx1 | tr -d ' \n')"
start_release || fail "the release did not come back with an API key"
ready 90 || fail "not ready after the restart with an API key"
code() { curl -s -o /dev/null -w '%{http_code}' "$@"; }
AUTH=(-H "Authorization: Bearer $APIKEY")
[ "$(code "http://127.0.0.1:$RPORT/healthz")" = 200 ] || fail "/healthz must stay open"
[ "$(code "http://127.0.0.1:$RPORT/readyz")" = 200 ] || fail "/readyz must stay open"
[ "$(code "http://127.0.0.1:$RPORT/v1/openapi.json")" = 401 ] || fail "/v1/openapi.json answered without the API key"
[ "$(code -H 'Authorization: Bearer wrong' "http://127.0.0.1:$RPORT/v1/openapi.json")" = 401 ] || fail "/v1/openapi.json accepted a wrong key"
[ "$(code "http://127.0.0.1:$RPORT/metrics")" = 401 ] || fail "/metrics answered without the API key"
[ "$(code -X POST "http://127.0.0.1:$RPORT/v1/processes/report/runs" -H 'content-type: application/json' -d '{}')" = 401 ] || fail "a run started without the API key"
echo "  OK: /healthz and /readyz are open; /v1 and /metrics answer 401 without the key"
OA=$(curl -s "${AUTH[@]}" "http://127.0.0.1:$RPORT/v1/openapi.json"); REL=$(curl -s "${AUTH[@]}" "http://127.0.0.1:$RPORT/v1/release")
echo "  OBSERVED: openapi $(echo "$OA" | jq -c '{openapi, title: .info.title, paths: (.paths|length)}' 2>/dev/null)"
echo "$OA" | jq -e '.openapi|startswith("3.")' >/dev/null 2>&1 || fail "/v1/openapi.json is not an OpenAPI 3 document: $(echo "$OA" | head -c 300)"
for pth in /healthz /readyz /metrics /v1/openapi.json /v1/release '/v1/processes/{id}/runs' '/v1/runs/{id}' '/v1/tasks/{token}/complete'; do
  echo "$OA" | jq -e --arg p "$pth" '.paths|has($p)' >/dev/null 2>&1 || fail "the OpenAPI document does not describe $pth"
done
[ "$(echo "$OA" | jq -r '.info.version')" = "$(echo "$REL" | jq -r '.bundleSha256')" ] || fail "the OpenAPI version is not the bundle digest of /v1/release"
echo "  OK: the OpenAPI 3 document describes the run, task, health and metrics routes and carries the bundle digest"
curl -s "${AUTH[@]}" "http://127.0.0.1:$RPORT/v1/release" >/dev/null
out=$(R -X POST "${AUTH[@]}" "http://127.0.0.1:$RPORT/v1/processes/report/runs" -H 'content-type: application/json' -d '{}'); code2=${out##*$'\n'}
case "$code2" in 2*) echo "  OK: a run starts with the key (HTTP $code2)";; *) fail "a run was refused with the right key (HTTP $code2)";; esac
M=$(curl -s -w '\n%{http_code}' "${AUTH[@]}" "http://127.0.0.1:$RPORT/metrics"); mcode=${M##*$'\n'}; M=${M%$'\n'*}
[ "$mcode" = 200 ] || fail "/metrics with the key answered HTTP $mcode"
for m in wayang_http_requests_total wayang_http_request_duration_seconds_count wayang_ready wayang_draining wayang_missing_secrets wayang_build_info; do
  echo "$M" | grep -q "^$m" || fail "/metrics has no $m"
done
echo "$M" | grep -E '^wayang_http_requests_total\{route="[^"]*"' | grep -q 'code="4xx"' || fail "/metrics does not count the refused (4xx) requests"
echo "$M" | grep -qE '^wayang_ready 1' || fail "/metrics says the release is not ready"
echo "  OBSERVED: $(echo "$M" | grep -E '^wayang_http_requests_total' | head -4 | tr '\n' ' ')"
echo "  OK: /metrics is Prometheus text with request counters (including the refused 4xx), latency, readiness and build info"
grep -E '"msg": ?"request"' "$WORK/release.log" | tail -1 | jq -e '.requestId and .method and .path and (.status|type=="number") and (.durationMs|type=="number")' >/dev/null 2>&1 \
  || fail "the release log has no JSON request line with requestId, method, path, status and durationMs"
echo "  OK: requests are logged as JSON lines: $(grep -E '"msg": ?"request"' "$WORK/release.log" | tail -1 | cut -c1-220)"
grep -qF "$APIKEY" "$WORK/release.log" && fail "the API key appears in the release log"
echo "$M$OA" | grep -qF "$APIKEY" && fail "the API key appears in /metrics or the OpenAPI document"
echo "  OK: the API key is not in the log, the metrics or the OpenAPI document"
kill -TERM "$RPID" 2>/dev/null; for _ in $(seq 1 40); do kill -0 "$RPID" 2>/dev/null || break; sleep 1; done; RPID=""
# ---- limits and traces (docs/RELEASE.md): a rate limit answers 429 with Retry-After and is not used up by unauthorised requests; one span per request
# (never the probes) goes to an OTLP collector with the configured headers, route templates only (no ids), and never the API key.
echo "== limits and traces: rate limit 5/min and a fake OTLP collector"
OPORT=14318; ODIR="$WORK/otlp"; mkdir -p "$ODIR"
python3 "$(dirname "$0")/fake-otlp.py" "$OPORT" "$ODIR" >"$WORK/otlp.log" 2>&1 &
OPID=$!
for _ in $(seq 1 20); do
  [ "$(curl -s -o /dev/null -w '%{http_code}' -X POST "http://127.0.0.1:$OPORT/nope")" = 404 ] && break; sleep 0.5
done
[ "$(curl -s -o /dev/null -w '%{http_code}' -X POST "http://127.0.0.1:$OPORT/nope")" = 404 ] || fail "the fake OTLP collector did not start: $(cat "$WORK/otlp.log")"
EXTRA_ENV="WAYANG_RATE_LIMIT_PER_MINUTE=5 OTEL_EXPORTER_OTLP_ENDPOINT=http://127.0.0.1:$OPORT OTEL_EXPORTER_OTLP_HEADERS=x-e2e-probe=ok OTEL_SERVICE_NAME=e2e-release"
start_release || fail "the release did not start with a rate limit and trace export"
ready 90 || fail "not ready with a rate limit and trace export"
for i in $(seq 1 20); do
  [ "$(code "http://127.0.0.1:$RPORT/v1/release")" = 401 ] || fail "an unauthorised request was not answered 401 (it must not be rate limited)"
done
echo "  OK: 20 unauthorised requests were all answered 401, none 429: they do not use up the budget"
LEAK="e2e-leak-probe-$RANDOM"
lc=$(code "${AUTH[@]}" "http://127.0.0.1:$RPORT/v1/runs/$LEAK")
case "$lc" in 429|5*) fail "the first authorised request after the unauthorised ones answered HTTP $lc (budget used up, or a server error)";; esac
n200=0; n429=0
for _ in $(seq 1 14); do
  c=$(curl -s -o /dev/null -D "$WORK/rl.hdr" -w '%{http_code}' "${AUTH[@]}" "http://127.0.0.1:$RPORT/v1/release")
  case "$c" in
    200) n200=$((n200 + 1));;
    429) n429=$((n429 + 1)); grep -qiE '^retry-after: *[1-9][0-9]*' "$WORK/rl.hdr" || fail "a 429 has no positive Retry-After: $(tr -d '\r' < "$WORK/rl.hdr" | head -5 | tr '\n' '|')";;
    *) fail "an authorised request answered HTTP $c during the burst";;
  esac
done
echo "  OBSERVED: burst of 14 /v1/release after one probe: $n200 x 200, $n429 x 429 (limit 5 per minute)"
[ "$n429" -ge 1 ] || fail "no request was rate limited in a burst of 15 against a limit of 5 per minute"
[ "$n200" -le 5 ] || fail "$n200 requests were accepted in the burst although the limit is 5 per minute"
echo "  OK: requests over the limit get 429 with a positive Retry-After"
spans() { cat "$ODIR"/*.json 2>/dev/null | jq -s '[.[] | .body.resourceSpans[]?.scopeSpans[]?.spans[]?]' 2>/dev/null; }
SP="[]"
for _ in $(seq 1 40); do
  SP=$(spans); [ -n "$SP" ] || SP="[]"
  [ "$(echo "$SP" | jq '[.[] | select(any(.attributes[]?; .key=="http.response.status_code" and .value.intValue=="429"))] | length')" -ge 1 ] && break
  sleep 1
done
echo "  OBSERVED: $(echo "$SP" | jq 'length') spans exported; routes: $(echo "$SP" | jq -r '[.[] | (.attributes[]? | select(.key=="http.route") | .value.stringValue)] | unique | join(", ")')"
echo "$SP" | jq -e 'length >= 1' >/dev/null || fail "no span reached the collector within 40 s"
echo "$SP" | jq -e 'any(.[]; any(.attributes[]?; .key=="http.response.status_code" and .value.intValue=="429"))' >/dev/null || fail "no span for a rate limited (429) request reached the collector"
echo "$SP" | jq -e 'any(.[]; any(.attributes[]?; .key=="http.response.status_code" and .value.intValue=="401"))' >/dev/null || fail "no span for an unauthorised (401) request reached the collector"
echo "$SP" | jq -e 'all(.[]; (any(.attributes[]?; .key=="http.route" and (.value.stringValue|test("^/(healthz|readyz|metrics)")))) | not)' >/dev/null || fail "a probe (/healthz, /readyz or /metrics) was exported as a span"
echo "$SP" | jq -e 'any(.[]; any(.attributes[]?; .key=="http.route" and .value.stringValue=="/v1/runs/{id}"))' >/dev/null || fail "the request for /v1/runs/<id> has no span with the route template /v1/runs/{id}"
[ "$(cat "$ODIR"/*.json | jq -r -s '[.[] | .body.resourceSpans[]?.resource.attributes[]? | select(.key=="service.name") | .value.stringValue] | unique | join(",")')" = e2e-release ] || fail "the exported service.name is not OTEL_SERVICE_NAME (e2e-release)"
cat "$ODIR"/*.json | jq -s -e 'all(.[]; .headers["x-e2e-probe"] == "ok")' >/dev/null || fail "the configured OTEL_EXPORTER_OTLP_HEADERS did not reach the collector"
grep -qF "$LEAK" "$ODIR"/*.json && fail "a run id from the request path ($LEAK) appears in the exported spans"
grep -qF "$APIKEY" "$ODIR"/*.json && fail "the API key appears in the exported spans"
echo "  OK: spans for the requests (including 401 and 429), none for probes, route templates without ids, service name and headers as configured, no API key"
kill -TERM "$RPID" 2>/dev/null; for _ in $(seq 1 40); do kill -0 "$RPID" 2>/dev/null || break; sleep 1; done
kill -0 "$RPID" 2>/dev/null && fail "SIGTERM did not stop the release after the limits and traces check"
RPID=""; kill "$OPID" 2>/dev/null; OPID=""; EXTRA_ENV=""
# ---- SIGTERM with a request in flight (docs/RUNBOOK-STANDALONE.md, "stop"): the request finishes and is answered, new work is refused with 503 and
# Retry-After, /readyz says draining, /healthz stays up, and the release logs "drained" (not "drain-timeout") and exits.
echo "== SIGTERM with a request in flight"
start_release || fail "the release did not start for the in-flight check"
ready 90 || fail "not ready for the in-flight check"
DR0=$(grep -cE '"msg": ?"drained"' "$WORK/release.log" 2>/dev/null); DT0=$(grep -cE '"msg": ?"drain-timeout"' "$WORK/release.log" 2>/dev/null)
python3 -c 'print("{}" + " " * 3000)' > "$WORK/slow-body.json"   # valid JSON ({} and white space), sent slowly: about 6 s in flight
curl -s -o "$WORK/inflight.body" -w '%{http_code}' --limit-rate 500 "${AUTH[@]}" -H 'Expect:' -X POST "http://127.0.0.1:$RPORT/v1/processes/report/runs" \
  -H 'content-type: application/json' --data-binary @"$WORK/slow-body.json" >"$WORK/inflight.code" 2>"$WORK/inflight.err" &
CPID=$!
INF=0
for _ in $(seq 1 80); do
  INF=$(curl -s "${AUTH[@]}" "http://127.0.0.1:$RPORT/metrics" | awk '/^wayang_http_in_flight_requests/ {print int($2)}')   # the /metrics request counts itself
  [ "${INF:-0}" -ge 2 ] && break; sleep 0.1
done
[ "${INF:-0}" -ge 2 ] || fail "the slow request never showed up as in flight (wayang_http_in_flight_requests=${INF:-none})"
echo "  OBSERVED: wayang_http_in_flight_requests=$INF (the slow upload and this probe); sending SIGTERM"
kill -TERM "$RPID" 2>/dev/null
SEEN=""
for _ in $(seq 1 50); do
  rc=$(curl -s -o "$WORK/ready.body" -w '%{http_code}' "http://127.0.0.1:$RPORT/readyz")
  if [ "$rc" = 503 ] && grep -q '"draining": *true' "$WORK/ready.body"; then SEEN=1; break; fi
  sleep 0.1
done
[ -n "$SEEN" ] || fail "after SIGTERM /readyz never answered 503 with draining=true (last: HTTP ${rc:-none} $(head -c 200 "$WORK/ready.body" 2>/dev/null))"
echo "  OK: /readyz answers 503 draining=true while the request is in flight"
[ "$(code "http://127.0.0.1:$RPORT/healthz")" = 200 ] || fail "/healthz must stay 200 while draining"
nc=$(curl -s -o /dev/null -D "$WORK/drain.hdr" -w '%{http_code}' "${AUTH[@]}" -X POST "http://127.0.0.1:$RPORT/v1/processes/report/runs" -H 'content-type: application/json' -d '{}')
[ "$nc" = 503 ] || fail "new work while draining answered HTTP $nc (expected 503)"
grep -qiE '^retry-after: *[1-9]' "$WORK/drain.hdr" || fail "the 503 while draining has no Retry-After"
echo "  OK: /healthz stays 200; a new run is refused with 503 and Retry-After"
wait "$CPID"; IC=$(cat "$WORK/inflight.code" 2>/dev/null)
case "$IC" in 2*) ;; *) fail "the request in flight at SIGTERM was answered HTTP ${IC:-none} (expected 2xx): $(head -c 300 "$WORK/inflight.body" 2>/dev/null) $(head -c 200 "$WORK/inflight.err" 2>/dev/null)";; esac
[ -n "$(jget id <"$WORK/inflight.body")$(jget runId <"$WORK/inflight.body")" ] || fail "the answer to the request in flight has no run id: $(head -c 300 "$WORK/inflight.body")"
echo "  OK: the request that was in flight finished and started a run (HTTP $IC)"
for _ in $(seq 1 40); do kill -0 "$RPID" 2>/dev/null || break; sleep 1; done
kill -0 "$RPID" 2>/dev/null && fail "the release did not exit after SIGTERM with a request in flight"
RPID=""
DR1=$(grep -cE '"msg": ?"drained"' "$WORK/release.log" 2>/dev/null); DT1=$(grep -cE '"msg": ?"drain-timeout"' "$WORK/release.log" 2>/dev/null)
[ "${DT1:-0}" -eq "${DT0:-0}" ] || fail "the release logged drain-timeout: it did not wait for the request in flight"
[ "${DR1:-0}" -gt "${DR0:-0}" ] || fail "the release exited without logging that it drained"
echo "  OK: drained (no drain-timeout) and exited"
# ---- operations: the backup and restore of docs/RUNBOOK-STANDALONE.md. Stop with SIGTERM, archive the data directory (it holds the state directory),
# restore it, start: a run that was waiting must come back with the same ticket and finish. A start on an empty directory is the control: it must know nothing.
echo "== backup: a waiting run survives stop, archive, wipe, restore, start"
start_release || fail "the release did not start for the backup check"
ready 90 || fail "not ready for the backup check"
out=$(curl -s -w '\n%{http_code}' "${AUTH[@]}" -X POST "http://127.0.0.1:$RPORT/v1/processes/report/runs" -H 'content-type: application/json' -d '{}'); code=${out##*$'\n'}; body=${out%$'\n'*}
case "$code" in 2*) ;; *) fail "the backup check could not start a run (HTTP $code)";; esac
RUN2=$(echo "$body" | jget id); [ -n "$RUN2" ] || RUN2=$(echo "$body" | jget runId)
for _ in $(seq 1 30); do
  st=$(curl -s "${AUTH[@]}" "http://127.0.0.1:$RPORT/v1/runs/$RUN2"); s=$(echo "$st" | jget status)
  [ "$s" = WAITING ] || [ "$s" = waiting ] && break; sleep 1
done
case "$s" in WAITING|waiting) ;; *) fail "the run of the backup check did not reach its user task (status: $s)";; esac
TOKEN2=$(echo "$st" | python3 -c 'import sys,json
d=json.load(sys.stdin); w=d.get("waiting") or []
print(w[0].get("token","") if w and isinstance(w[0],dict) else "")' 2>/dev/null)
[ -n "$TOKEN2" ] || fail "the run of the backup check has no ticket"
kill -TERM "$RPID" 2>/dev/null; for _ in $(seq 1 40); do kill -0 "$RPID" 2>/dev/null || break; sleep 1; done
kill -0 "$RPID" 2>/dev/null && fail "SIGTERM did not stop the release for the backup"
RPID=""
tar -C "$WORK" -cf "$WORK/backup.tar" data || fail "could not archive the data directory"
LIST=$(tar -tf "$WORK/backup.tar"); [ -n "$LIST" ] || fail "the archive is empty"
echo "  OBSERVED: archived $(du -k "$WORK/backup.tar" | cut -f1) KiB; files: $(echo "$LIST" | grep -c -v '/$')"
grep -q 'data/state/waits.json' <<<"$LIST" || fail "the archive has no data/state/waits.json (the tickets)"
rm -rf "$DATA"; mkdir -p "$DATA"
start_release || fail "the release did not start on an empty data directory"
ready 90 || fail "not ready on an empty data directory"
c=$(curl -s -o /dev/null -w '%{http_code}' "${AUTH[@]}" "http://127.0.0.1:$RPORT/v1/runs/$RUN2")
echo "  CONTROL: an empty data directory answers HTTP $c for the run (it must not be a 2xx)"
case "$c" in 2*) fail "the control is broken: a release on an empty data directory knows the run";; esac
kill -TERM "$RPID" 2>/dev/null; for _ in $(seq 1 40); do kill -0 "$RPID" 2>/dev/null || break; sleep 1; done; RPID=""
rm -rf "$DATA"
tar -C "$WORK" -xf "$WORK/backup.tar" || fail "could not restore the archive"
start_release || fail "the release did not start on the restored data directory"
ready 90 || fail "not ready on the restored data directory"
s=$(curl -s "${AUTH[@]}" "http://127.0.0.1:$RPORT/v1/runs/$RUN2" | jget status)
echo "  OBSERVED: the run after the restore: $s"
case "$s" in WAITING|waiting|RUNNING|running) ;; *) fail "the restored data directory does not hold the run (status: $s)";; esac
T2=$SECONDS
while :; do
  out=$(curl -s -D "$WORK/complete2.hdr" -w '\n%{http_code}' "${AUTH[@]}" -X POST "http://127.0.0.1:$RPORT/v1/tasks/$TOKEN2/complete" -H 'content-type: application/json' -d '{}'); code=${out##*$'\n'}
  case "$code" in 2*) break;; 409) ;; *) fail "completing the restored ticket answered HTTP $code (expected 200, or 409 while its node is restored)";; esac
  [ $((SECONDS - T2)) -ge "${RECOVERY_WAIT:-150}" ] && fail "the restored ticket was still refused (409) after ${RECOVERY_WAIT:-150}s"
  sleep 2
done
for _ in $(seq 1 30); do s=$(curl -s "${AUTH[@]}" "http://127.0.0.1:$RPORT/v1/runs/$RUN2" | jget status); case "$s" in COMPLETED|completed|DONE) break;; esac; sleep 1; done
echo "  OBSERVED: the restored run, completed with its original ticket after $((SECONDS - T2))s: $s"
case "$s" in COMPLETED|completed|DONE) ;; *) fail "the restored run did not complete (status: $s)";; esac
echo "  OK: backup and restore keep a waiting run and its ticket"
kill -TERM "$RPID" 2>/dev/null; for _ in $(seq 1 40); do kill -0 "$RPID" 2>/dev/null || break; sleep 1; done; RPID=""
echo "RESULT: one process; the run survived kill -9 and completed; OpenAPI, metrics, JSON logs and graceful shutdown behave as docs/RELEASE.md says; a stop, archive and restore keeps a waiting run and its ticket (docs/RUNBOOK-STANDALONE.md)"
