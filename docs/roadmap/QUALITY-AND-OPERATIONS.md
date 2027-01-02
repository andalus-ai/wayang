# QUALITY AND OPERATIONS

> Extracted from the former `docs/ROADMAP.md` by concern. Original checklist text, dates, status markers, caveats, and verification boundaries are preserved.

> Scope: Verification standards, acceptance scenarios, cross-cutting quality requirements, and operational resilience.

### Phase 0 — Baseline, boundaries, and verification (P0)
- [ ] Complete the Aljabr-to-Wayang capability source/build/publication audit before adding computational adapters. See [Aljabr Capability Integration Matrix](../architecture/ALJABR-CAPABILITY-INTEGRATION-MATRIX.md).
- [ ] Verify exact Aljabr module source, focused tests, JDK compatibility, published artifacts and clean consumer resolution for the first numerical/linear-algebra slice.
- [ ] Keep statistics, broad classical ML, DataFrame and general NLP capabilities marked planned until their source and test evidence is established.

- [ ] Reconcile current source, module graph, docs, and actual Maven build.
- [ ] Keep verification claims accurate; add a reproducible CI build/test baseline.
- [ ] Separate Studio authoring responsibilities from the independent Console product boundary.
- [ ] Inventory existing extension points, connector implementations, executor handlers, profiles, and release packaging.
- [ ] Document unsupported BPMN constructs and runtime durability limits.

**Exit criteria:** A clean architecture/module map, known verification baseline, and no ambiguous ownership between Wayang, Gamelan, Andalus, Console, and Numou.


### Phase 9 — Observability and operational resilience (P1)

- [ ] Standardize metrics, logs, traces, events, and execution correlation.
- [ ] Add bounded local buffering and replay for management telemetry.
- [ ] Add fleet health, worker capacity, component latency, and failure views.
- [ ] Add multi-node persistence/fan-out where required.
- [ ] Test Console outage, network partition, stale heartbeat, and recovery.
- [ ] Keep operational telemetry separate from sensitive workflow payloads.

**Exit criteria:** Operators can diagnose a distributed execution without making Console a runtime dependency.


## 8. Cross-cutting non-functional requirements

- **Security:** signed packages, least-privilege capabilities, tenant isolation, secret references, TLS/mTLS, audit, and explicit trust boundaries.
- **Reliability:** idempotency, bounded retries, deadlines, cancellation, backpressure, drain, crash recovery, and no implicit exactly-once claims.
- **Compatibility:** semantic versions for plugins and APIs, explicit runtime compatibility ranges, schema evolution, and conformance tests.
- **Performance:** embedded path must avoid unnecessary serialization/network overhead; remote path must expose queueing and transport costs.
- **Portability:** definitions and deployment manifests must not embed host-specific secrets or implementation-only Java types.
- **Observability:** correlation across workflow, component, worker, and management operations without leaking payloads or credentials.
- **Native support:** build-time inclusion is the supported default for Quarkus native; dynamic class loading is an explicitly separate JVM capability.
- **Operations:** runtime must continue safely through management-plane outages; management commands must be authenticated, authorized, idempotent, and auditable.


## 9. Initial end-to-end acceptance scenario

The first full vertical slice should prove:

1. Compose a workflow containing an EIP node and an agent task.
2. Publish and compile the definition.
3. Generate a minimal package with a component/dependency lock.
4. Deploy one component embedded and one to a remote worker.
5. Register the runtime and worker with Wayang Console.
6. Discover capabilities and reconstruct the deployed workflow in read-only preview.
7. Execute through the selected workflow engine.
8. Observe correlated execution events in Console.
9. Disconnect Console and prove execution continues.
10. Reconnect and reconcile observed inventory/state.
11. Stop/drain a worker and verify in-flight behavior and failure handling.
12. Reject an incompatible or unsigned plugin before activation.


### Phase 0 — source-level baseline review

- [x] Inspected the active Maven reactor, runtime module, current extension SPI, component descriptor/registry, executor catalog, profiles, and architecture documentation.
- [ ] Full Maven/CI verification remains outstanding; no build or test execution is claimed from this source review.


### Goal and ownership

Provide one stable error identity and diagnostic contract across Wayang's Java backend, REST/WebSocket/gRPC boundaries, Flutter Studio, capability packs, plugins, generated runtimes and remote workers. Backend and frontend implementations remain language-native and independently deployable. The canonical architecture and examples live in [Wayang Error Management](../ERROR-MANAGEMENT.md).

- Wayang owns platform-level error taxonomy, API translation and Studio presentation.
- Gamelan remains authoritative for durable workflow run lifecycle and retry execution. Wayang adapts Gamelan failures without creating a competing retry loop.
- Andalus remains authoritative for agent execution. Wayang preserves source identity and adds Wayang operation context.
- Connectors and plugins retain their own failure semantics while contributing validated, namespaced error definitions.
- Shared wire-level DTO/schema intended for Console or generated runtimes should be evaluated for extraction to Wayang Core only after the contract is stable; do not introduce an unverified Core dependency.


### Contract decisions

- Core code format: `WYG-{DOMAIN}-{NUMBER}`; codes are stable, never reused, and centrally allocated.
- Keep code, HTTP status, category, severity, retryability and user presentation distinct.
- Adopt an RFC 9457-inspired response with Wayang extensions (code, category, severity, retryable, traceId, correlationId, timestamp and bounded field violations).
- Maintain compatibility with the current `{code,message,details}` API until versioning or an additive migration strategy is approved. Do not silently break existing clients.
- Never expose stack traces, SQL, credentials, tokens, internal hostnames/paths or sensitive workflow data. Diagnostic details are bounded and permission-gated.
- Retry metadata is advisory; the owning engine decides retries based on idempotency, deadlines, budgets and side effects.
- Generate Java/Dart catalogs, localization keys and reference documentation from one machine-readable registry; generated artifacts are not edited manually.


### Delivery order and acceptance criteria

1. **Inventory and contract freeze:** inventory existing `ApiException`, REST mappers, WebSocket error frames, gRPC status mapping, frontend transport parsing and engine/connector adapters. Publish a code allocation policy, JSON schema and compatibility fixtures. Acceptance: every current error path is mapped or explicitly listed as a gap; no public behavior is changed in this step.
2. **Backend foundation:** introduce typed error definitions, safe error envelope, central transport mapping and correlation propagation. Preserve causes in protected diagnostics. Acceptance: REST, WebSocket and gRPC mappings are deterministic; unknown exceptions are sanitized; tenant/security context is not leaked.
3. **Frontend foundation:** introduce a typed Dart error model/parser, localization resolver and presentation policy. Acceptance: known, unknown, malformed and legacy responses are handled; raw server exception strings are never treated as trusted display copy.
4. **Registry generation and governance:** establish canonical YAML/JSON definitions and schema validation; generate Java/Dart definitions and docs. Acceptance: duplicate/invalid codes fail CI, deprecated codes remain reserved, generated output is reproducible.
5. **Mode and engine adoption:** cover Agent Builder, Integration/EIP, BPMN/DMN, cross-mode composition, import/export, publishing, deployment and Gamelan/Andalus adapters. Acceptance: source codes survive adapter boundaries and failures include operation/run/node context where available.
6. **Plugin and capability-pack extension:** add validated namespace registration, collision detection, compatibility metadata and removal-safe historical references. Acceptance: invalid or conflicting plugin catalogs fail closed; untrusted plugin messages are sanitized and bounded.
7. **Diagnostics UX and operations:** add a permission-gated Error Inspector with code lookup, trace/correlation search, related run/node/plugin context, copy/export and documentation links. Integrate with existing observability without making diagnostics availability an execution dependency.
8. **Hardening and release:** add contract, compatibility, fuzz/bounds, sanitization, localization and cross-engine tests; document rollout and deprecation. Acceptance: supported transports and modes pass the published conformance suite and verification evidence is recorded.


### Current gaps to verify before marking progress

- The current API guide documents a legacy `{code,message,details}` shape, not the proposed WEM envelope.
- The API guide documents 409/422 behavior but does not establish a complete stable code catalog.
- Flutter currently documents generic transport/provider patterns; a shared typed error parser and localized presentation policy are not established by this roadmap entry.
- WebSocket and gRPC error mappings need explicit inventory and conformance tests.
- Plugin error namespace registration, generated catalog tooling, Error Inspector and cross-engine source-code preservation require implementation evidence.

Do not mark a phase complete based on documentation, an interface, or a sample catalog alone. Record exact test commands, results and unverified environments in the implementation progress section.



### Wayang Core consumption audit — 2026-12-30

**Status: source-backed audit recorded; existing adapters remain opt-in; no Core release or consumer migration claimed.** See [Core consumption audit](../architecture/CORE-CONSUMPTION-AUDIT.md).

- Verified the current Core reactor: `wayang-core-model`, `wayang-core-plugin-manifest`, `wayang-core-plugin-package`, `wayang-core-plugin-package-testkit`, and `wayang-worker-process`.
- Verified Wayang's existing optional `wayang-adapter-core` metadata projection and `wayang-adapter-worker-process` transport bridge. These are the migration seams; preserve Wayang runtime contracts and behavior behind them.
- Core's immutable component/plugin metadata overlaps with Wayang runtime descriptors, but is not a drop-in replacement. Wayang-only fields are preserved under namespaced metadata with diagnostics; typed ports and schema references are not inferred.
- Keep `NodeDescriptor` / capability-pack registry distinct from Core's deployable component metadata and typed plugin contribution inventory. They describe different layers.
- Keep BPMN, DMN, EIP, agent/workflow semantics, runtime execution, WEM error catalog, and Console persistence/application services in their owning products. Core currently has no implemented Java management-contract artifact in the inspected reactor.
- Core remains `0.1.0-SNAPSHOT` with Java 17 baseline; Wayang main targets Java 25 / Quarkus 4.0.2. Core worker-process dependency pins also differ from parent Jackson/NetworkNT properties and require convergence review.
- **Next gates:** preserve/add lossless-or-diagnostic adapter tests; characterize manifest v1/v2 parity; reconcile dependency versions; publish an immutable Core release only after explicit version selection; build Wayang from a clean cache with authenticated package resolution; run full CI on the exact consumer head.
- Console management contract extraction remains blocked on a separate source-backed Console audit and golden wire fixtures. Do not migrate protobuf/DTOs or remove local implementations before mixed-version interoperability is proven.



### Core adapter test compilation repair — 2026-12-30

**Status: malformed JSON-escaping test fixture corrected; CI verification pending.**

- Corrected the Java string literals in `WayangCoreMetadataMapperTest.canonicalJsonSortsMapKeysAndEscapesStrings` so the test supplies a value containing a line feed, quote, and trailing backslash and compares the expected canonical JSON representation.
- No production mapper behavior, public API, or existing tests were removed or changed beyond correcting the invalid fixture syntax.
- This fixes the test-compilation failure observed in the `wayang-core-adapter` CI job on main; the full CI matrix must still complete before considering the baseline green.



### HTTP active-connection policy revocation — 2026-12-31

**Status: implementation and focused regression tests authored; Maven/CI verification pending. HTTP producer remains disabled.**

- Added `ActiveConnectionRegistry` to track connecting and established sockets by tenant and policy.
- Connector captures a policy generation before provider lookup and registers the socket before TCP connect. A generation change before registration fails closed; a policy-change event closes every registered socket, including already-returned connections.
- `PinnedConnection` owns the revocation lease and closes/deregisters it at exchange completion.
- Policy administration must share the registry across connectors, call `beginPolicyChange(tenantId, policyId)` before changing policy state, and call the returned `PolicyChange.complete()` only after the provider sees the committed policy. New connections remain blocked during the update. Multi-process deployments need the barrier in every process; this registry is process-local.
- Tests cover active socket closure and the revision-check/registration race. Tests are authored; no passing Maven or CI result is claimed.
- This does not enable HTTP execution, add pooling/retries/redirects/credentials, or provide distributed revocation.
