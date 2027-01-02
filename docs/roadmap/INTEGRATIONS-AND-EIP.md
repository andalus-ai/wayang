# INTEGRATIONS AND EIP

> Extracted from the former `docs/ROADMAP.md` by concern. Original checklist text, dates, status markers, caveats, and verification boundaries are preserved.

> Scope: Apache Camel, Integration IR, engine-neutral connector SPI, transport security, EIP compatibility, and integration operations.


## 4A. Apache Camel integration-engine migration

### Numeric JSON body routing — 2027-01-02

- [x] Add schema-v7 numeric CBR predicates for strict greater-than, strict less-than, and inclusive bounded ranges.
- [x] Compare JSON numbers with exact `BigDecimal` / `BigInteger` semantics; reject coercion from strings, null, booleans, malformed ranges, reversed bounds, and excessive numeric precision/scale.
- [x] Keep schema v1-v6 contracts and canonical output unchanged; require schema v7 for the new operators.
- [ ] Verify the Integration IR and Camel module tests and full repository CI. The preceding schema-v6 PR's CI exposed a Java source compilation error in `ConditionExpression`; this branch repairs that source, but successful verification is not yet claimed. The same workflow also exposed unrelated current-main Studio and agent-module compilation failures that must be tracked separately.


Decision: Apache Camel is the primary EIP/protocol execution engine. Wayang owns the canonical integration definition, visual authoring, validation, governance, packaging and deployment lifecycle; Camel owns route execution, EIP primitives and supported protocol components. Gamelan remains responsible for durable business workflows, not ordinary message routing.

Kafka connector direction (staged; not yet implemented in the Camel adapter): the existing `wayang-endpoints-kafka` extension remains supported. The Camel-backed connector is an additive Integration IR capability, not a replacement for that extension. It must use a typed, versioned Kafka endpoint contract and an administrator-owned cluster policy resolver; broker addresses, credentials, arbitrary Kafka/Camel options and raw endpoint URIs must never come from workflow definitions. Producer and consumer support must declare their delivery/acknowledgement, group, offset, ordering and retry semantics explicitly. Do not advertise Kafka in the Camel runtime descriptor until policy resolution, secret handling and broker-backed contract tests are implemented.

- [x] Select Apache Camel as the integration-engine direction.
- [x] Introduce wayang-integration-spi as the engine-neutral runtime/provider boundary.
- [x] Define and version canonical Integration IR, schema v1, canonical JSON, and route validation.
- [x] Add the typed Kafka endpoint declaration in Integration IR schema v4, with bounded producer/consumer settings and no workflow-supplied broker or credential fields; preserve schema v1-v3 serialization.
- [x] Define the engine-neutral Kafka cluster-policy SPI contract: authenticated tenant context, exact topic/operation request, bounded resolved policy, and fail-closed denial semantics. Runtime policy-provider wiring and deployment-time orchestration remain open.
- [x] Define the tenant-scoped Kafka SASL credential resolver and short-lived closeable credential-material contract with defensive copies and owned-buffer zeroization. Trusted provider wiring, authenticated service integration, and end-to-end secret lifecycle verification remain open.
- [x] Add an immutable, administrator-wired Kafka credential-provider registry: workflow references can select only pre-registered provider IDs; unknown providers deny, duplicates fail startup, and provider errors propagate.
- [x] Add the Wayang API-core adapter from the authenticated `Principal` to `AuthenticatedTenantContext` and a concrete Kafka credential provider backed by the existing tenant-scoped encrypted `SecretService`. The reference key selects a base name with `.username` and `.password` secret entries; missing halves deny.
- [x] Register the credential resolver as a CDI application-scoped bean in the API server. The trusted producer registers the Wayang secret provider only when `SecretsConfig` exposes the encrypted secret service; otherwise it supplies an empty fail-closed registry. Deployment-time policy/credential orchestration and end-to-end secret lifecycle verification remain open.
- [ ] Repair and verify the Camel Core runtime/compiler regression (merge-conflict fragments removed; route dispatch is now mutually exclusive; focused Maven/CI verification is pending).
- [x] Add the engine-neutral IntegrationRuntimeProviderRegistry: trusted ServiceLoader/explicit wiring, stable provider IDs, deterministic ordering, duplicate rejection and runtime-result validation (tests authored; CI pending).
- [x] Add the initial immutable Camel logical-capability registry, duplicate ownership checks, runtime injection, and descriptor derivation; declarations remain non-executable until a typed provider exists (tests authored; Maven/CI verification pending).
- [ ] Add versioned provider metadata, API compatibility ranges, dependency declarations and provider health/lifecycle contracts before treating this as the complete extension registry.
- [x] Add the executable CamelEndpointAdapterProvider SPI: trusted ServiceLoader/explicit registration, stable provider identity/version, component/role declarations, typed endpoint compilation, component-scheme validation, URI credential/fragment/control-character rejection, and runtime descriptor capability reporting (compiler/security tests authored; CI pending).
- [x] Add the trusted, versioned CamelEipPatternCompiler SPI, immutable duplicate-safe registry, ServiceLoader discovery, custom pattern validation/dispatch, compiler-assigned route identity checks, runtime capability advertisement, and focused tests (CI pending).
- [ ] Extract each built-in route-shape compiler from CamelRouteCompiler behind the new SPI; preserve the reviewed built-in allowlist and existing policy checks.
- [x] Add governed Camel routing slip and dynamic router patterns: ordered endpoint-ID routing slip; exchange-scoped dynamic destination resolution; deployment allowlists; bounded 32-hop limits; fail-closed unknown destinations; runtime tests authored (Maven/CI verification pending).
- [ ] Add a route-plan validation/optimization pipeline and provider-neutral immutable execution plan before expanding the supported EIP graph shapes.
- [ ] Harden governed file delivery with durable claim/checkpoint/ack state, poison-file policy and crash/restart recovery; current in-memory bounded ledger is not a durable delivery guarantee.
- [ ] Verify Camel Quarkus compatibility with Quarkus 4.0.2 before adding a Quarkus adapter.
- [ ] Add the policy-gated Camel Kafka endpoint contract and runtime adapter; retain the existing `wayang-endpoints-kafka` extension and require parity/security tests before enabling it.
- [x] Derive runtimeProviderIds from trusted EngineAdapterDescriptor metadata for the selected adapters, emit them in release provenance, and resolve them into approved Maven artifact roots; lock the provider IDs and include only selected provider modules in generated POMs (Apache Camel maps to wayang-integration-camel; tests authored, CI pending).
- [ ] Prune unused DMN/EIP/agent transitive modules from the embedded runtime by extracting optional handler adapters; verify generated dependency trees and clean-start behavior for each feature profile.
- [ ] Add authenticated, schema-validated agent invocation through the Andalus adapter; Camel must not own agent/model/tool execution.
- [ ] Migrate additional connectors and EIP patterns behind parity tests; retain the existing engine until parity is demonstrated.
- [ ] Add broker-backed recovery, delivery and operational tests.

### Executable Camel EIP pattern compiler SPI — 2027-01-02

- Added the trusted `CamelEipPatternCompiler` contract and immutable `CamelEipPatternCompilerRegistry`, with stable provider IDs/versions, custom logical pattern ownership, duplicate rejection, reserved built-in pattern protection, and ServiceLoader discovery.
- The Integration IR validator now accepts custom pattern IDs only when an executable compiler is installed. The Camel route compiler dispatches routes containing custom pattern IDs to their owning compiler and rejects routes whose custom pattern IDs are split across providers.
- Compiler context supplies immutable typed IR, endpoint definitions, tenant/integration/deployment identity, a compiler-assigned route ID/source URI, and a role-aware endpoint resolver. Provider output cannot replace the route identity or source URI.
- Runtime descriptors advertise installed custom pattern capabilities. Providers remain trusted application-classpath code; this is not a workspace plugin sandbox.
- Added focused tests for custom compilation, version metadata, duplicate ownership and built-in pattern override rejection. CI verification is pending; no test pass is claimed.
- Built-in route-shape dispatch is still implemented in the existing compiler. Extracting those implementations into independent built-in providers is a separate follow-up; this milestone does not claim the hardcoding has been fully removed.

### Executable Camel endpoint provider SPI — 2027-01-02

- Added `CamelEndpointAdapterProvider` as the executable endpoint extension contract; it receives typed Integration IR and tenant/deployment-scoped identity rather than raw workflow-supplied Camel URIs.
- The immutable registry validates provider IDs, component IDs, versions, supported endpoint roles and duplicate ownership. Default runtime startup discovers providers only from the trusted application classpath; hosts can inject an explicit registry.
- Linear, CBR, fan-out, routing-slip and dynamic-router target/source compilation now resolves non-built-in endpoint components through the provider registry.
- The compiler rejects URI scheme spoofing, user-info credentials, credential-like query keys, fragments and control characters. Endpoint secret references remain denied until a governed credential-resolution SPI exists.
- Added provider compilation and URI-boundary tests. PR #1824 is merged; CI was queued at merge time, and no successful test result is claimed by this roadmap entry.

See [Camel Runtime Extensibility and Execution Boundaries](../architecture/integration/CAMEL-RUNTIME-EXTENSIBILITY.md), docs/decisions/ADR-APACHE-CAMEL-INTEGRATION-ENGINE.md and the Integration / ESB architecture.


### WPF-004E6G — Active coordinator cancellation integration

- Added a thread-safe `CancellationSignal` contract and a source-compatible coordinator overload accepting the signal and bounded cancellation policy.
- Coordinator protocol reads now poll cancellation while awaiting a frame instead of relying on thread interruption to unblock an arbitrary stream.
- Cancellation stops the pending read wait, sends a correlated CANCEL frame, and escalates through cooperative wait, graceful termination request and whole-sandbox kill.
- Cancelled attempts close the output receiver and discard staging; failures to confirm termination or cleanup are surfaced for quarantine. No receipts are returned.
- Added a blocked-read cancellation test asserting CANCEL correlation, forced whole-sandbox kill and staging cleanup.
- Cancellation is observed at protocol-frame boundaries; an already-running host-side sink callback is not preempted. Keep such operations bounded.
- No local Maven result or CI success is claimed. Production process/container integration and adversarial backend race tests remain open; provider execution remains disabled.

### Operation-aware connector conformance — 2026-12-21

- Added reusable `OperationConnectorContract` assertions for descriptor/executable identity parity, actual pinned dispatch, conflicting legacy selector resistance, and rejection of unsupported ids/versions before network access.
- Applied the contract to all five built-in Google Calendar and Sheets operations using the fake HTTP server; each case asserts exactly one request with the expected HTTP method and endpoint fragment.
- Existing focused connector tests remain in place for payload semantics and legacy workflow-node compatibility.
- Applied the contract to Gmail `search@1.0.0`, `read@1.0.0`, and `send@1.0.0`, including multi-request search behavior, mutable selector resistance, unsupported-version rejection, and legacy `call(config, inputs)` compatibility.
- Verified Gmail metadata: search/read require `gmail.readonly`; send requires `gmail.send`, is a WRITE, has EXTERNAL side effects, and is non-idempotent.
- Extension-facing conformance requirements are documented in `AGENTS.md` and `docs/OPERATION-CONNECTOR-TESTKIT.md`. The shared helper was subsequently extracted into the `wayang-operation-testkit` artifact by PR #1542.
- External OAuth extensions still need to adopt the shared conformance suite before being treated as production-ready operation-aware connectors.
- CI status is pending at the time this entry was authored; no test pass is claimed.



### WEM — release-center integration audit — 2026-12-21

**Status: screen/controller and shell navigation implemented; focused widget tests authored; CI verification pending.**

- Added `ReleaseScreen` as the Studio-owned controller for project selection, release form state, preview requests and archive generation.
- Registered the Release destination in the platform section catalog and shell screen-builder map, ordered alongside Configuration and retained as a common destination in every Studio authoring mode.
- Connected `WayangRepository.planRelease` to the existing panel; structured preview exceptions are converted with `WemErrorPresentation`.
- Project/form changes invalidate the old preview and its diagnostics so a stale plan cannot be downloaded for changed inputs.
- Connected `downloadRelease` to `FilePicker.platform.saveFile`; archive-generation/save failures have their own panel feedback and are not labelled preview failures. Cancelling the save dialog does not report success.
- Added mounted widget tests for structured preview failure and distinct archive-generation failure.
- Added an explicit empty-project state so release preparation cannot appear available without a project.
- Added an injectable archive-save boundary while retaining `FilePicker.platform.saveFile` as the production default; a cancellation regression test verifies no success notification is emitted.

**Remaining:** verify the Flutter analyzer and test suite in CI, add project/form transition coverage, and verify save behavior on each supported platform. This workflow generates and saves an archive; it does not deploy or activate the application.


### Operation connector test kit — 2026-12-21

- Added `wayang-operation-testkit` as a dedicated Maven reactor module, with a public JUnit 5 contract helper and only the runtime SPI plus JUnit API as compile dependencies.
- Added the test-kit dependency to `wayang-connectors` with Maven `test` scope; the artifact is not a production dependency of the connector module.
- Migrated the built-in Google Calendar/Sheets and Gmail conformance tests to the shared package and removed the former module-local helper.
- Added extension-author documentation covering Maven coordinates, descriptor parity, pinned dispatch, conflicting selectors, request probes, multi-request operations, fail-before-I/O behavior and required provider-specific companion assertions.
- The artifact is available in the reactor; remote Maven publication is not implemented by this change.
- GitHub Actions verification has not yet completed; no Maven or CI pass is claimed.



### Operation connector descriptor metadata contract — 2026-12-21

- Added `ExpectedMetadata` and `assertDescriptorMetadata` to the shared `wayang-operation-testkit` API.
- The assertion checks exact operation id/version coverage and validates the reviewed access level, required OAuth scopes, idempotency and side-effect classification for each descriptor. Duplicate or missing identities fail the contract.
- Migrated Gmail, Google Calendar and Google Sheets metadata assertions to the shared contract; provider-specific expected values remain authored and reviewed in the connector tests rather than inferred by the test kit.
- Kept payload, request mapping, legacy workflow behavior and authorization-policy tests in their existing focused suites; descriptor metadata assertions do not replace those tests.
- GitHub Actions verification is pending; no Maven or CI pass is claimed.



### Operation connector test-kit self-tests — 2026-12-22

- Added dedicated JUnit tests for descriptor parity, descriptor metadata expectations, defensive scope copying, pinned dispatch probes, and fail-before-I/O behavior.
- Covered missing, extra, duplicate and null descriptors; invalid or empty inputs; metadata mismatches across access, scopes, idempotency and side-effect classification; incorrect request count/method/route; and unsupported operation versions.
- Added the JUnit Jupiter test engine in test scope for the test-kit module; the public helper's JUnit API dependency remains available to downstream test consumers.
- Maven and GitHub Actions have not yet been run or verified for this increment.

### Operation connector test kit — 2026-12-21

- Added `wayang-operation-testkit` as a dedicated Maven reactor module, with a public JUnit 5 contract helper and only the runtime SPI plus JUnit API as compile dependencies.
- Added the test-kit dependency to `wayang-connectors` with Maven `test` scope; the artifact is not a production dependency of the connector module.
- Migrated the built-in Google Calendar/Sheets and Gmail conformance tests to the shared package and removed the former module-local helper.
- Added extension-author documentation covering Maven coordinates, descriptor parity, pinned dispatch, conflicting selectors, request probes, multi-request operations, fail-before-I/O behavior and required provider-specific companion assertions.
- The artifact is available in the reactor; remote Maven publication is not implemented by this change.
- GitHub Actions verification has not yet completed; no Maven or CI pass is claimed.



### Operation connector test-kit request-delta validation correction — 2026-12-23

- Corrected `assertPinnedDispatch` to reject a zero or negative expected request delta with `IllegalArgumentException`, matching its invalid-argument contract rather than reporting a JUnit assertion failure.
- Tightened the regression test to assert the exception type and diagnostic message.
- The merged PR #1549 CI run exposed this test failure in `OperationConnectorContractTest.pinnedDispatchRejectsUnsupportedIdentityAndInvalidProbeArguments`; this follow-up addresses that exact failure.
- Other CI failures in the same run included the Andalus adapter build, Studio analyzer, and Gamelan install step; those are separate from this test-kit correction. No green full-workflow result is claimed.

### Operation connector test-kit registry publication — 2026-12-25

- [x] Add separate Maven profiles for GitHub Packages and Maven Central Portal publishing.
- [x] Add a GitHub Release workflow that publishes the test kit and its required runtime dependency closure, not a dangling test-kit-only artifact.
- [x] Configure Central source/Javadoc attachments, GPG signing, Central Portal deployment validation and manual portal approval (auto-publish disabled).
- [x] Gate Central publication behind `ENABLE_MAVEN_CENTRAL_PUBLISH` and fail early when required secrets or legal/POM metadata are absent.
- [x] Enforce release-tag and Maven-version parity.
- [x] Document consumer configuration, required credentials and registry-specific behavior in `docs/MAVEN-PUBLISHING.md`.
- [x] Reuse the existing `LICENSE.md` dual-license terms and declare AGPL-3.0-only plus the separate commercial licensing note in the root Maven POM.
- [ ] Verify the `tech.kayys.wayang` namespace with Sonatype (the namespace prefix corresponds to the `kayys.tech` domain) or explicitly decide a different Maven groupId.
- [ ] Configure Central Portal user-token and GPG signing secrets, publish the GPG public key, and enable the Central workflow only after the prerequisites are satisfied.
- [ ] Publish a first release to GitHub Packages, verify the full dependency graph from a clean external consumer project, and set package visibility deliberately.
- [ ] Validate a Central Portal deployment and manually approve its publication.
- **Verification status:** workflow and POM configuration are authored but have not been exercised by GitHub Actions or a real registry upload. No publication is claimed.



### Apache Camel integration — canonical IR foundation — 2026-12-25

**Status: Java model, allowlist validator, focused tests, and repository agent instructions authored; Maven execution and CI verification pending.**

- Added wayang-integration-ir as a standalone engine-neutral Maven module and registered it in the reactor and BOM.
- Added typed integration/endpoint/route graph records, endpoint direction, secret references, bounded retry/dead-letter policy, component catalog, and structured validation diagnostics.
- Validator checks allowlisted components and EIP patterns, duplicate IDs, route start/source/destination references, endpoint roles, edge references, and reachability. Cycles are accepted for loop patterns.
- Added AGENTS.md rules to prevent Camel types/DSL/URI syntax leaking into IR/SPI and to gate Camel Quarkus on verified Quarkus 4.0.2 compatibility.
- Existing EIP execution remains unchanged. No Camel runtime/compiler is included in this milestone.
- Focused JUnit tests are authored. Maven and GitHub Actions have not been run; no passing result is claimed.

**Next:** define the versioned JSON Schema and canonical serializer, then implement the Camel Core adapter/compiler behind the runtime SPI with mock-endpoint tests and parity coverage. Do not introduce Camel Quarkus until official Quarkus 4 compatibility is established.



### Apache Camel integration — Integration IR schema v1 and canonical JSON — 2026-12-25

**Status: JSON Schema resource, deterministic serializer, SHA-256 helper, and focused tests authored; Maven execution and CI verification pending.**

- Added the draft 2020-12 JSON Schema v1 resource to `wayang-integration-ir`; unknown object fields are rejected.
- Added dependency-free `CanonicalIntegrationJson` with explicit field order, sorted object-map keys, preserved array order, explicit nulls, JSON string escaping, UTF-8 SHA-256, and fail-closed schema-version handling.
- Added focused JUnit tests for stable output, map-order independence, escaping, explicit nulls, unsupported schema versions, and the standard SHA-256 test vector.
- Updated Integration IR and Integration / ESB architecture docs.
- No Camel dependencies or runtime implementation are added. Existing EIP execution remains unchanged.
- Maven and GitHub Actions have not been run or verified; no passing result is claimed.

**Next:** build the isolated Camel Core adapter/compiler behind `IntegrationRuntime`, beginning with a deliberately small allowlisted subset and Camel Mock endpoint tests. Before runtime work, reconcile supported Camel Core version and Java 25 compatibility; do not add Camel Quarkus until official compatibility with Quarkus 4.0.2 is established.



### Apache Camel integration — initial Camel Core adapter slice — 2026-12-25

**Status: adapter/compiler implementation and focused tests authored; Maven execution and CI verification pending. Not production protocol-ready.**

- Added the isolated `wayang-integration-camel` module and registered it in the Maven reactor and Wayang BOM.
- Implemented the engine-neutral `IntegrationRuntime` SPI using Camel Core 4.22.3, the Java 25 LTS baseline.
- Added a strict Integration IR v1 JSON boundary: duplicate keys, unknown fields, trailing tokens, digest mismatch, and artifact metadata mismatch are rejected.
- Compiles only `direct` logical endpoints and `wayang.send` nodes on one connected, acyclic linear path. Endpoint URIs are generated internally from tenant/integration/deployment/endpoint identity.
- Unsupported conditions, branching, joins, cycles, endpoint options, secrets, retries, and DLQ policies fail closed.
- Added compiler and Camel Mock lifecycle/message-flow tests.
- Existing `wayang-integration` execution remains unchanged. No external protocol connector, delivery guarantee, or migration parity is claimed.
- Camel Quarkus remains excluded until compatibility with Quarkus 4.0.2 is verified.

**Next:** execute the module and reactor Maven tests, resolve any API/build issues, then expand the compiler only alongside explicit semantics and parity tests for each new EIP/connector capability.



### Apache Camel integration — canonical artifact boundary enforcement — 2026-12-25

**Status: implementation and regression test authored; Maven and CI verification pending.**

- Require Camel runtime input JSON to match the exact bytes produced by the Integration IR v1 canonical serializer after strict parsing.
- Reject valid JSON with reordered object fields even when its SHA-256 correctly matches the supplied non-canonical bytes.
- Keep the artifact digest check, canonical-form check, and integration metadata check as distinct boundary validations.
- Add a regression test proving rejection occurs before any Camel route is installed.

This closes the gap between the artifact's canonical-byte contract and runtime acceptance. It does not provide publisher authenticity or a digital signature; SHA-256 remains an integrity check, not an identity proof.

### Apache Camel integration — runtime isolation and lifecycle regression coverage — 2026-12-25

**Status: focused regression tests and architecture notes authored; Maven execution and CI verification pending.**

- Added tests that verify generated Camel direct endpoint names are opaque, repeatable for the same identity, and distinct across tenant, integration, deployment, and endpoint identity.
- Added runtime lifecycle coverage for idempotent close, stopped deployment status after shutdown, and rejection of deploy/undeploy after closure.
- No production runtime behavior or public SPI contract changed.
- These tests do not establish durable deployment recovery, cross-process isolation, distributed lifecycle coordination, or production readiness.
- Existing EIP execution remains unchanged; no Camel Quarkus integration or external protocol connector was introduced.
- Maven and GitHub Actions have not been run or verified; no passing result is claimed.

**Next:** run the Camel module and full reactor test suites, resolve any compile/API failures, then add one new compiler capability at a time with explicit delivery semantics and parity coverage against the existing EIP executor.


### Apache Camel integration — runtime lifecycle hardening — 2026-12-25

**Status: implementation and regression tests authored; Maven and CI verification pending.**

- Reject multiple compiled routes claiming the same logical `direct` source endpoint. This avoids relying on implicit Camel Direct multi-consumer behavior.
- Reject cycles in the integration-wide endpoint-to-route dispatch topology; per-route acyclicity alone does not prevent recursive re-entry across routes.
- Make route cleanup idempotent when a route is already absent.
- Permit undeploy retries after partial route removal; remaining routes are still cleaned up and the deployment reaches STOPPED only after all owned routes are absent.
- Apply the same safe-if-absent cleanup helper to deployment rollback.
- Add regression coverage for duplicate source ownership and partial-removal undeploy recovery.

This is in-process lifecycle hardening only. It does not add durable deployment recovery, external protocol components, or distributed coordination.



### Apache Camel integration — HTTP connector security contract — 2026-12-25

**Status: design ADR authored; no connector implementation or verification.**

- Defined prerequisites for the first network-facing connector: typed logical endpoint configuration, administrator-managed egress policy, connection-time DNS/IP validation, redirect denial, TLS verification, secret references, header restrictions, and bounded time/payload/resource limits.
- Restricted the initial planned connector to an HTTP producer; listeners/webhooks and advanced transport modes remain out of scope.
- Added an adversarial test matrix covering SSRF address classes, DNS rebinding, redirects, header injection, secrets, timeouts, payload limits, and lifecycle cleanup.
- The Camel adapter remains direct-only. No HTTP dependency, IR model, egress-policy SPI, secret resolver, or connector was added. No Maven/CI verification is claimed.

**Next:** implement the engine-neutral typed endpoint contract and egress-policy/secret-provider SPI as a separate, reviewed change before implementing Camel HTTP transport.


### Apache Camel integration — governed condition IR schema v3 — 2026-12-25

**Status: IR/schema-v3 contract, semantic validation, Camel Core compiler/runtime implementation, and Camel Mock tests authored; Maven execution and CI verification pending.**

- Added typed HEADER_EQUALS condition expressions with stable IDs and explicit expression-reference / default-branch edge fields.
- Added schema v3 and canonical serialization for `conditionExpressions`, `conditionExpressionId`, and `defaultBranch`; v1/v2 canonical shapes remain unchanged.
- Added semantic validation for unique expression IDs, resolved condition references, one router, one explicit default, conditional branches, and terminal wayang.send targets.
- Accepted the engine-neutral contract ADR. User-controlled strings remain inert data; no Camel Simple, scripting, OGNL, or arbitrary predicate compilation is allowed.
- Camel Core runtime descriptor now advertises `pattern:wayang.content-based-router` in the implementation branch. HEADER_EQUALS uses case-insensitive header-name lookup, exact String equality, first-match edge order, and explicit default fallback. Missing/non-string values fall through; operands are never compiled as Camel expression source. No migration parity with the existing Wayang EIP executor is claimed.

**Next:** run the full Maven reactor and Camel Mock tests, fix any API/runtime failures, then add a broader EIP conformance suite before treating the adapter as production-ready.


### Apache Camel integration — typed HTTP endpoint contract v2 — 2026-12-25

**Status: engine-neutral model, schema-v2 resource, canonical serializer support, validation rules, and focused tests authored; Maven execution and CI verification pending. No HTTP transport is enabled.**

- Added typed HTTP producer configuration with an administrator-managed destination policy ID, closed method enum, safe relative path template, bounded connect/response timeouts, bounded request/response sizes, and redirect policy fixed to DENY.
- Added schema v2 as a separate resource. Schema v1 and its canonical byte representation remain unchanged; v2 canonical serialization includes an explicit nullable `httpConfiguration` field.
- Added semantic validation: HTTP requires schema v2 and typed configuration, is producer-only, and rejects generic endpoint properties and unmodeled secret mappings. Non-HTTP endpoints cannot carry HTTP configuration.
- Added tests for path/authority/traversal rejection, placeholder syntax, timeout/payload bounds, v1 canonical compatibility, v2 serialization, and endpoint governance.
- No egress-policy SPI, secret-provider SPI, DNS/IP connection enforcement, Camel HTTP dependency, or transport was added. Existing adapter remains direct-only.
- Maven and GitHub Actions have not been run; no passing result is claimed.

**Next:** define the runtime-neutral egress-policy and secret-provider SPIs, including a transport seam that binds validated DNS results to the actual socket connection. Do not implement the Camel HTTP producer until those enforcement contracts and adversarial tests are in place.



### Apache Camel integration — governed egress policy and DNS-pinned destination SPI — 2026-12-25

**Status: engine-neutral contracts and focused JUnit tests authored; Maven execution and CI verification pending. HTTP transport remains disabled.**

- Added `wayang-integration-egress-spi` as a separate dependency-free Java module and registered it in the Maven reactor and BOM.
- Added tenant-scoped `EgressPolicyProvider`, exact-host `EgressPolicy`, pluggable `DnsAddressResolver`, `DestinationRequest`, `DestinationResolver`, and resolver-issued `ValidatedDestination`.
- Added fail-closed policy enforcement for tenant/policy identity, exact IDN-normalized hostname, scheme, port, complete DNS answer set, and bounded DNS expiry.
- Rejects private, loopback, link-local, multicast, unspecified, documentation, IPv4-mapped private, and selected IPv6 special/transition ranges. A mixed DNS answer set is rejected as a whole.
- The validated destination exposes numeric socket addresses and preserves the original hostname for TLS SNI, certificate verification, and HTTP authority. Its constructor is package-private to prevent consumers from manufacturing a trusted result.
- Initial policy is public-unicast-only. Explicit enterprise private CIDR access is not implemented.
- Added focused tests for allow/deny paths, tenant isolation, missing policy, IDN normalization, IPv4/IPv6 special-use addresses, mixed answer sets, TTL bounds, and socket target output.
- No HTTP client, Camel HTTP dependency, socket connection, secret provider, redirect handling, or transport integration is added. Existing Camel adapter remains unchanged and HTTP execution remains disabled.
- Maven tests and GitHub Actions have not been run or verified; no passing result is claimed.

**Next:** harden and verify the codec with adversarial framing/header tests, write-timeout strategy, cancellation under blocked reads/writes, and lifecycle tests. Keep authentication out until a separate secret-provider contract is reviewed. Do not enable the Camel HTTP producer until adversarial transport tests and Maven/CI verification pass.

### Apache Camel integration — bounded HTTP/1.1 codec — 2026-12-25

**Status: implementation and deterministic unit tests authored; Maven execution and CI verification pending. HTTP request execution remains isolated and is not wired into Camel.**

- Added `Http11Request`, `Http11Response`, `Http11ProtocolException`, and `Http11Codec` in `wayang-integration-http-transport`.
- The codec consumes only `PinnedConnection`; it generates Host, Connection: close, and Content-Length and allows only `accept`, `content-type`, and `x-correlation-id` request headers.
- Enforces origin-form path checks, configured request/response body limits, bounded status/header/chunk lines and aggregate response headers.
- Supports Content-Length and chunked response bodies; rejects ambiguous framing, duplicate Content-Length, unsupported transfer codings, malformed/folded headers, informational/upgrade responses, close-delimited bodies, and all 3xx redirects.
- Uses one request per connection and closes the pinned socket after the exchange. No credentials, cookies, arbitrary headers, proxies, pooling, automatic retries, Camel HTTP component, or route compiler integration.
- Read timeouts use socket SO_TIMEOUT. Java blocking socket writes have no native write timeout in this implementation; external socket close is the cancellation mechanism. A bounded write-timeout design remains open.
- Focused tests are authored; Maven and GitHub Actions have not been run. No passing result is claimed.


### Apache Camel integration — pinned HTTP socket/TLS foundation — 2026-12-25

**Status: implementation and deterministic unit tests authored; Maven execution and CI verification pending. HTTP request execution remains disabled.**

- Added `wayang-integration-http-transport`, a Java-only module depending on the engine-neutral egress SPI; registered it in the Maven reactor and BOM.
- `PinnedSocketConnector` accepts only `ValidatedDestination`, connects to its numeric `InetSocketAddress` targets, rechecks expiry before attempts and before returning, and retries only within the same validated answer set.
- HTTPS layers the TLS socket over the already-connected TCP socket, uses the approved DNS hostname for SNI, and enables HTTPS endpoint identification. No trust-all TLS or hostname-based socket reconnect is provided.
- Added deterministic tests for numeric target use, failover within the validated set, expiry rejection, timeout bounds, and TLS identity parameters.
- This is not an HTTP client: no request codec, arbitrary headers, credentials, redirects, pooling, Camel HTTP dependency, or enabled HTTP producer is included.
- Maven and GitHub Actions have not been run; no passing result is claimed.


### Apache Camel integration — active deployment idempotency — 2026-12-25

**Status: implementation and focused regression tests authored; Maven execution and CI verification pending.**

- Treat `(tenantId, integrationId, version)` as the active deployment identity inside one Camel runtime instance.
- Return the original deployment receipt for a repeated deploy with the same canonical definition digest; do not install duplicate routes.
- Reject different canonical content claiming the same active identity, and block replacement while an earlier deployment is stopping or failed cleanup.
- Release the active identity only after successful undeploy; a later intentional redeploy receives a new deployment ID.
- Keep the SPI engine-neutral; no idempotency key or Camel type was added to the public contract.

**Limitations:** the registry is in-memory and is lost on process restart. This does not coordinate runtime replicas, establish caller identity, or authorize tenant access. Durable deployment records and an authenticated tenant-aware invocation boundary remain open. Maven and GitHub Actions have not been run; no passing result is claimed.



### Apache Camel integration — HTTP/1.1 transport hardening — 2026-12-25

**Status: implementation and focused regression tests authored; Maven execution and CI verification pending. HTTP remains isolated from Camel.**

- Ensure the codec owns and closes `PinnedConnection` for validation failures as well as successful/failed network exchanges, including request-size rejection before the first write.
- Generate `Host` from the approved DNS hostname and actual pinned destination port so non-default ports are preserved.
- Tighten Content-Length parsing to decimal digits only; reject chunk extensions and all chunk trailers until a separately reviewed trailer contract exists.
- Keep ambiguous framing, unsupported transfer codings, redirects, close-delimited bodies, and malformed line/header data fail-closed.
- Add regression tests for connection cleanup, full Host authority, signed Content-Length rejection, and trailer rejection.
- Maven tests and GitHub Actions have not been run; no passing result is claimed. The write-timeout limitation remains open.


### Apache Camel integration — bounded HTTP/1.1 write deadline and cancellation — 2026-12-25

**Status: bounded writer implementation and deterministic stalled-write regression test authored; Maven execution, real socket/TLS integration tests, and CI verification pending. HTTP remains isolated from Camel.**

- Added `Http11WritePolicy` with validated timeout and maximum concurrent writer settings. The default policy is 30 seconds and 64 concurrent writes per codec instance; runtime owners should share codec instances and tune the limit to deployment budgets.
- Added `BoundedSocketWriter`: request header/body write and flush execute on Java 21 virtual threads behind a fair bounded semaphore. The monotonic deadline includes admission wait and the full write/flush operation.
- On timeout or caller interruption, close the owning `PinnedConnection` before returning and interrupt the writer task. Never retry a partially written request. The writer task releases its permit only after it exits; if socket/TLS close cannot unblock a task, bounded admission fails closed rather than creating unlimited writer threads.
- Added a deterministic stalled-output test asserting timeout propagation and connection closure.
- The write policy is a transport/runtime policy, not a new Integration IR field; existing schema v1/v2/v3 canonical representations and endpoint constructors remain unchanged.
- Read timeout remains socket SO_TIMEOUT set by `PinnedSocketConnector`; it bounds each blocking read, not the total response duration.
- No real socket/TLS cancellation behavior has been verified. Maven and GitHub Actions have not been run; no passing result is claimed. Camel HTTP remains disabled.


### Apache Camel integration — loopback HTTP socket integration coverage — 2026-12-25

**Status: real TCP/HTTP loopback integration tests and TLS-parameter preservation test authored; Maven execution, CI, and a real TLS handshake test remain pending. HTTP remains isolated from Camel.**

- Added a JDK ServerSocket loopback test that exercises the actual PinnedSocketConnector, numeric loopback destination, HTTP/1.1 request serialization, response parsing, and connection lifecycle. It uses no public network or DNS.
- Added a stalled-peer loopback test that verifies the configured socket read timeout propagates and the codec closes the connection.
- Expanded TLS parameter tests to prove applying the approved hostname preserves pre-existing protocol, cipher-suite, and client-auth restrictions while enabling SNI and HTTPS endpoint identification.
- Test server reads are bounded; loopback fixtures are test-only and do not relax the production egress policy.
- A cryptographic client/server TLS handshake with a test certificate is not yet covered. The current TLS tests verify parameter configuration, not certificate-chain or hostname-verification success/failure at handshake time.
- Maven and GitHub Actions have not been run; no passing result is claimed. No Camel HTTP component or route wiring is introduced.

### Apache Camel integration — tenant trust boundary and invocation isolation — 2026-12-25

**Status: public API boundary regression test and security contract documented; no authentication or tenant authorization implementation is claimed.**

- Confirmed the Camel runtime exposes lifecycle operations through the engine-neutral `IntegrationRuntime` SPI; the CamelContext remains private and its test accessor is package-scoped.
- Added a regression test that rejects a public CamelContext accessor and checks that public runtime method signatures do not expose Camel types.
- Documented that generated `direct:` endpoint URIs are internal routing addresses, not credentials or authorization tokens.
- Explicitly documented that `IntegrationArtifact.tenantId` is trusted caller metadata, not authenticated identity. The adapter currently does not authenticate deploy callers or independently authorize tenant claims.
- Required future deployment/invocation services to derive tenant identity from a server-established authenticated context. No caller-supplied tenant ID, deployment ID, or endpoint URI may serve as the authorization decision.

**Remaining gap:** authenticated tenant identity propagation and authorization belong at the trusted control-plane/service boundary. Do not add a generic message-send API or claim tenant authorization until that identity source is defined and tested. Maven/CI verification pending; no passing result claimed.



### Apache Camel integration — authenticated deployment service boundary — 2026-12-26

**Status: transport-neutral application service and focused unit tests authored; Maven execution and CI verification pending.**

- Added `INTEGRATION_DEPLOY`, mapped by the existing Numu permission convention to `wayang.integration.deploy`. Existing non-admin roles do not receive it implicitly; ADMIN continues to imply all permissions.
- Added an API-core `IntegrationDeploymentService` that requires an already-resolved `Principal`, checks the explicit deployment permission, and requires exact tenant equality between that principal and the integration artifact before calling the engine-neutral runtime SPI.
- Kept authentication and identity resolution outside Integration SPI and Camel. No Keycloak, Numu, JWT, Quarkus, REST, or Camel types were added to the application service contract.
- Added tests proving authorized same-tenant delegation, denial without deployment permission, and denial of a cross-tenant artifact before runtime invocation.

**Limitations of this service increment:** the service trusts its caller to supply a principal resolved by the server authentication boundary. The subsequent deploy-only REST endpoint is tracked below; tenant-aware undeploy/status, persisted integration ownership, invocation, and real Quarkus/Numu end-to-end wiring remain open. Maven and CI verification are pending; no passing result is claimed.



### Integration REST deployment endpoint — 2026-12-27

**Status: implementation and focused resource tests authored; Maven and CI verification pending.**

- Added `POST /api/v1/integrations/deployments` to the REST API. Tenant identity is taken from the authenticated request principal; the body cannot choose a tenant.
- Canonicalizes the typed Integration IR and computes the digest server-side, then delegates to the API-core `IntegrationDeploymentService` and the engine-neutral runtime SPI.
- Added a lazy process-scoped runtime registry using `ServiceLoader`, provider selection (`wayang.integration.runtime.provider`) and runtime ID configuration (`wayang.integration.runtime.id`). The API server packages the Camel Core provider at runtime without importing Camel classes in REST source.
- Added tests for principal-derived tenant, permission denial before runtime invocation, missing request body, and unsupported schema version.
- No existing modules, classes, tests, or routes were removed or renamed.

**Limits:** deploy-only; no durable registry, tenant-scoped status/undeploy, cross-replica coordination, restart recovery, or public invocation endpoint. The Camel runtime remains in-process and volatile. Do not describe this endpoint as production-grade durable deployment until a persistent tenant-scoped ownership registry and its concurrency/recovery tests exist. Maven and GitHub Actions have not been run; no pass is claimed.



### Integration deployment persistence — API-core contract and JDBC adapter — 2026-12-30

**Status: API-core contract, PostgreSQL JDBC adapter/schema, authenticated REST orchestration, production JDBC default, and conservative startup invalidation are implemented on this branch. Maven/CI and live PostgreSQL verification for this increment are pending. Provider-specific runtime status/reattachment remains open.** See [ADR-DURABLE-INTEGRATION-DEPLOYMENT-REGISTRY.md](../decisions/ADR-DURABLE-INTEGRATION-DEPLOYMENT-REGISTRY.md).

- The merged API-core `IntegrationDeploymentStore` contract provides atomic reservation, tenant-scoped identity/deployment lookup, and optimistic revision transitions.
- The immutable `IntegrationDeploymentRecord` verifies the supplied SHA-256 digest against the retained canonical definition. Lifecycle states are `RESERVED`, `DEPLOYING`, `ACTIVE`, `FAILED`, `UNKNOWN`, `STOPPING`, and `STOPPED`.
- The merged in-memory reference implementation supports deterministic single-process tests only; it is not durable and does not coordinate replicas.
- The current JDBC increment adds `JdbcIntegrationDeploymentStore` in the existing `wayang-store-jdbc` module, with database uniqueness for tenant/integration/version and tenant/deployment ID, transaction-backed reservation, tenant-scoped reads, and optimistic lifecycle updates.
- Added idempotent schema bootstrap registration and PostgreSQL integration tests for digest replay/conflict, tenant isolation, duplicate deployment IDs, concurrent reservation, lifecycle transitions, stale revisions, and failure/retry context.
- The REST deployment service now reserves the tenant-scoped identity before resolving/invoking the runtime, persists runtime IDs and lifecycle outcomes, returns the persisted receipt for duplicate ACTIVE submissions, and records ambiguous runtime failures as UNKNOWN. Non-ACTIVE existing records fail closed rather than causing a blind second runtime invocation.
- The JDBC store and in-memory reference store allow a revisioned DEPLOYING-to-DEPLOYING checkpoint so asynchronous providers can persist their runtime ID without being falsely marked ACTIVE.
- Startup reconciliation atomically changes pre-start RESERVED/DEPLOYING/ACTIVE/STOPPING rows to UNKNOWN, increments revisions, and preserves runtime IDs. Newer rows are excluded by a strict startup timestamp cutoff; JDBC uses one conditional UPDATE to avoid read/modify/write races.
- The REST startup observer logs invalidated rows. It never auto-redeploys and does not claim remote runtime termination or Camel route recovery; provider-specific status/reattachment remains required.
- The REST module provides the JDBC store and initializes only the Integration deployment ledger schema when the store bean is created.
- No JDBC, Quarkus, Camel, or SQL dependencies were added to API Core. Existing generic deployment lifecycle modules and existing source paths remain intact.
- PostgreSQL tests are gated by `WAYANG_TEST_JDBC_URL`; no live-database pass is claimed unless that environment is configured and the test actually executes.

**Next implementation sequence:** validate CI and live PostgreSQL behavior; define an engine-neutral provider capability for querying/reattaching runtime deployments and resolving UNKNOWN without blind redeployment; then add tenant-scoped status/undeploy operations with authorization and concurrency tests. This conservative startup step prevents stale ACTIVE claims but does not restore runtime execution or establish cross-replica runtime coordination.




### Egress address classification — RFC 9637 IPv6 documentation prefix — 2026-12-30

**Status: focused code/test/doc change authored; Maven and CI verification pending.**

- Added explicit rejection for `3fff::/20`, the IPv6 documentation prefix registered by RFC 9637 and marked not globally reachable by IANA.
- Added regression cases at `3fff::/20` and its upper boundary, plus a positive boundary assertion for `3fff:1000::1` immediately outside the reserved `/20`.
- Kept the existing IPv4/IPv6 classifier, egress policy contract, and socket-pinning behavior otherwise unchanged. No connector is enabled and no network policy is relaxed.
- The classifier remains a conservative application-layer filter, not a replacement for firewall/cloud egress controls. Review the IANA special-purpose registries as part of future address-classifier changes.



### Governed egress — DNS rebinding and in-flight expiry tests — 2026-12-30

**Status: adversarial transport regression tests and ADR/roadmap updates authored; Maven/CI verification pending.**

- Added a resolver-to-transport regression test where the DNS test double would return a public address first and loopback on a subsequent lookup. The transport must use only the validated numeric socket target and the resolver invocation count must remain one.
- Added an in-flight expiry test that advances a controllable clock during socket connect; the connector must reject the expired plan and close the socket before returning a connection.
- Kept the tests hermetic with recording sockets. No external network calls, live DNS, production egress changes, or Camel HTTP enablement.
- Existing resolver, transport, TLS, and HTTP codec tests remain in place; no existing tests were removed.

### Integration runtime inspection contract — 2026-12-30

**Status: engine-neutral inspection SPI, Camel Core process-local implementation, and API-core provider/instance-aware read-only inspector are implemented; durable state reconciliation and REST status operations remain open.**

- Added explicit inspection outcomes: `PRESENT`, `NOT_FOUND`, and `UNSUPPORTED`. The default SPI implementation is `UNSUPPORTED`; an empty legacy status lookup is not treated as proof of absence.
- Camel Core advertises `lifecycle:inspect` and reports active/stopped deployment entries from its own process-local registry.
- A newly created Camel Core runtime reports identifiers from an earlier runtime instance as `NOT_FOUND`. It does not restore routes, reattach deployments, or automatically resolve durable `UNKNOWN` records.
- This result is authoritative only within the selected Camel Core runtime instance. It does not prove remote runtime termination, establish tenant authorization, or provide cross-replica coordination.
- Added `ProviderAwareIntegrationDeploymentInspector` for durable `UNKNOWN` records. It requires exact persisted provider ID, concrete runtime instance ID, and runtime deployment ID; a provider is not invoked when provider or legacy identity checks fail.
- A `NOT_FOUND` observation is accepted only after the selected runtime descriptor matches the exact persisted instance. A different/new Camel process cannot resolve the old instance's deployment as stopped.
- The inspector is read-only. It does not mutate the durable ledger, redeploy, or own/close the supplied runtime. Unsupported, unavailable, mismatched, and legacy-unbound records remain unresolved.
- Focused API-core tests cover exact identity matching, cross-instance NOT_FOUND rejection, same-instance NOT_FOUND, provider mismatch, legacy/missing IDs, unsupported/unavailable providers, and non-UNKNOWN records. Maven and CI execution are pending; no passing result is claimed.
- Next gate: define and test an explicit reconciliation policy that maps only authoritative observations to legal optimistic store transitions. Keep tenant-scoped status/undeploy REST endpoints gated on that work.

### Egress policy-change refresh boundary — 2026-12-30

**Status: next-resolution policy refresh regression authored; immediate revocation of already-issued plans remains open.**

- Added a resolver test that changes the tenant-scoped policy between calls and verifies the next resolution rejects the revoked hostname before DNS is invoked.
- The resolver fetches policy on each resolution; this is not an immediate revocation mechanism for a `ValidatedDestination` already issued before the policy change.
- Updated the egress ADR to state the limitation explicitly. The current socket connector does not re-query policy before each socket attempt/failover; this remains a hard gate before HTTP producer enablement.
- No production policy, DNS, or transport behavior changed. Existing tests remain in place.

### Integration deployment runtime-instance ownership — 2026-12-30

**Status: implementation authored; Maven, PostgreSQL integration tests and CI verification pending.** This increment persists the concrete runtime instance separately from the configured logical runtime ID and provider ID.

- `RuntimeDescriptor` now exposes a concrete `instanceId`; the compatibility constructor assigns a process-local UUID, while providers may supply a stronger provider-owned identity. Providers must keep the descriptor identity stable for the lifetime of a runtime object.
- `IntegrationDeploymentRecord` stores nullable `runtimeInstanceId`. The durable deploy service captures it and persists it in the initial `RESERVED -> DEPLOYING` transition before calling `runtime.deploy`.
- In-memory and JDBC stores preserve runtime instance identity and reject rebinding it to another instance. JDBC adds `runtime_instance_id` and upgrades existing tables with `ADD COLUMN IF NOT EXISTS`.
- Existing rows remain null because their historical runtime instance cannot be inferred safely. Such records are not eligible for automatic reconciliation.
- This is an ownership prerequisite only. It does not inspect provider state, reattach routes, resolve `UNKNOWN`, or expose status/undeploy APIs.

**Next gate:** implement provider-aware, read-only inspection that requires an exact provider ID, persisted runtime instance ID and runtime deployment ID match. Only authoritative observations from that exact runtime may be considered for durable state transitions. Legacy null identities, mismatched instances and unsupported/ambiguous providers remain `UNKNOWN`.


### DNS-rebinding fixture compilation repair — 2026-12-30

**Status: test-source correction authored; CI verification pending.**

- Resolve the public and hypothetical rebound addresses before entering the DNS resolver lambda. This keeps checked address-resolution exceptions in the test method (which declares them) rather than in a resolver callback that cannot throw them.
- Preserve the security assertion: the resolver is invoked once and the connector uses the first validated numeric address; the hypothetical second answer remains loopback.
- No production resolver/connector behavior, existing test assertions, or security policy is changed. HTTP producer remains disabled pending full transport and integration verification.

### HTTP transport connection-time policy revalidation — 2026-12-30

**Status: implementation and focused regression tests authored; CI/Maven verification pending. HTTP producer remains disabled.**

- `PinnedSocketConnector` now requires an `EgressPolicyProvider`; there is no public policy-free constructor or connect path.
- Re-reads the current tenant-scoped policy before every numeric address attempt and again after TCP/TLS establishment before returning a `PinnedConnection`.
- Fails closed for missing/failed policy lookup, tenant or policy identity mismatch, or revoked hostname/scheme/port. A policy denial aborts the operation rather than falling through to another address.
- Added regression coverage for policy revocation before socket creation, between failed-address failover attempts, and during connect (the new socket must be closed). Existing DNS pinning and in-flight expiry tests remain.
- This is connection-time revocation, not continuous revocation of a socket already returned to its caller. Active-connection lifetime/revocation semantics remain open; do not claim that an already-active socket is forcibly terminated by a policy update.
- No Camel HTTP producer, redirect support, credential handling, connection pooling, or automatic retries were enabled.



### Camel Kafka deployment-time security orchestration — 2026-12-31

**Status: ordered security coordinator and focused regression tests authored; integration into the durable deployment pipeline and CI verification remain open.**

- Added `KafkaDeploymentSecurityCoordinator` in API core. It requires a server-resolved `Principal`, `INTEGRATION_DEPLOY`, and exact principal/artifact tenant equality before invoking either provider.
- Resolves the exact requested cluster policy first and verifies that the returned policy is scoped to the requested policy ID, topic, operation, consumer group and no-wider workload limits.
- Resolves SASL credentials only after policy authorization succeeds, using the credential reference returned by that trusted policy. TLS-only policies do not invoke the SASL credential resolver.
- Returns a closeable deployment-security result; callers must close it immediately after constructing client authentication configuration and wipe their own temporary character-array copies.
- Regression tests cover unauthorized and cross-tenant short-circuiting, policy denial, policy-scope mismatch, resolver tenant context, credential ordering, TLS behavior and missing credentials.
- This increment does not yet invoke the coordinator from `IntegrationDeploymentService` or a REST deployment flow, does not supply a concrete Kafka policy provider, and does not construct Camel routes or broker clients. Kafka remains disabled and must not be advertised.

**Next gate:** wire this coordinator into the authenticated integration deployment path without changing non-Kafka deployments, define trusted administrator-owned policy-provider configuration, and verify authorization-before-side-effects through the API deployment tests and full Maven CI.



### Integration deployment observation reconciliation policy — 2027-01-02

**Status: API-core policy and focused regression tests authored; Maven/CI verification pending. No status or undeploy REST endpoints are enabled by this increment.**

- Added `IntegrationDeploymentReconciliationService`: tenant-scoped lookup precedes provider selection/inspection; exact provider, concrete runtime instance, and runtime deployment identity are enforced by the read-only inspector.
- Exact-instance `NOT_FOUND` transitions `UNKNOWN -> STOPPED`. Exact-instance `PRESENT` maps only `DEPLOYING`, `ACTIVE`, `STOPPING`, and `STOPPED` observations to corresponding durable states.
- Provider `FAILED` remains `UNKNOWN` because the current provider inspection contract does not include a trustworthy failure reason. Provider `UNKNOWN`, unsupported/unavailable providers, mismatched identities, and legacy null instance IDs also remain unresolved.
- Every mutation uses the revision captured before provider inspection. Concurrent updates win; stale reconciliation returns a conflict outcome and is never silently retried.
- Tests cover exact-instance state mapping, exact-instance NOT_FOUND, cross-instance rejection, unsupported/failed/unknown observations, tenant isolation, provider mismatch, and a concurrent-writer race.
- No REST status/undeploy/list endpoints, auto-redeploy, runtime reattachment, cross-replica coordination, or exactly-once guarantees are added.
- Next gate: run API-core and JDBC module tests plus PostgreSQL-backed integration tests in CI; then review provider ownership and runtime selection wiring before exposing any tenant-scoped management endpoint.



### Camel file and database endpoint contracts — 2027-01-02

**Status: Integration IR schema v5 contract and validation authored; Camel route execution remains disabled and unverified.**

- [x] Add typed file endpoint configuration using a runtime-owned storage-policy ID, relative directory, filename pattern and bounded file/poll limits.
- [x] Add typed database endpoint configuration using a runtime-owned data-source policy and administrator-approved statement ID; raw SQL and connection details are excluded from workflow definitions.
- [x] Preserve schema v1-v4 canonical serialization and publish schema v5 separately.
- [x] Validate endpoint component/configuration pairing, operation/role compatibility, path traversal rejection and resource bounds.
- [x] Add a tenant-aware storage-policy resolver SPI and an immutable operator-configured filesystem resolver with per-tenant policy IDs, read/write permissions and resource ceilings.
- [x] Preflight every file endpoint's tenant policy, secure root and relative directory before activating Camel routes.
- [x] Open absolute storage roots from the filesystem root through SecureDirectoryStream handles with NOFOLLOW_LINKS; fail closed on symbolic-link path components or unsupported providers.
- [x] Add secure relative traversal, bounded streaming reads/writes, bounded directory scanning, symlink filtering and non-overwriting temporary-file publication.
- [ ] Prove deployment-specific root provenance and adversarial path/race behavior on supported filesystems and operating systems.
- [ ] Define archive/move-after-read policy, acknowledgement and recovery semantics; the current primitive explicitly rejects moveAfterRead.
- [ ] Add trusted database policy/data-source and statement-catalog resolution; implement parameterized SELECT/EXECUTE with transaction, timeout, cancellation, row-limit and connection-pool lifecycle contracts.
- [x] Add a governed Camel file consumer (timer-backed polling) and producer (Direct-backed write) path using the secure storage policy resolver; keep file capabilities absent unless a resolver is injected.
- [x] Add Camel compiler and temporary-directory runtime tests for file consumer delivery, process-local duplicate suppression, producer writes and no-overwrite behavior.
- [ ] Define durable file acknowledgement/idempotency, archive/move-after-read, restart recovery and transactional fan-out semantics before claiming reliable delivery.
- [ ] Add a streaming consumer body path above the initial 16 MiB memory-backed ceiling and configurable poll cadence.
- [ ] Add database-backed SQL component execution and contract tests after trusted database policy/statement registry exists.
- [ ] Add restart, duplicate-delivery, idempotency, partial-file, poison-record and shutdown/recovery tests; define acknowledgement and transaction boundaries.
- [ ] Run IR, Camel and full reactor Maven/CI verification. No test/build pass is claimed by this roadmap entry.

Existing wayang-integration and WayangEipExecutor remain untouched and operational.

### Camel structured JSON mapping — implementation authored; CI verification pending (2027-01-02)

- Added the bounded `wayang.json-transform` compiler/runtime pattern for JSON object `set`, `remove`, and same-parent `rename`.
- Added strict dotted-property path validation (maximum 16 levels; simple property identifiers only), literal JSON parsing with duplicate-key/trailing-token rejection, and 16 KiB literal / 1 MiB message limits.
- Added runtime coverage for nested set/rename/remove and compiler rejection coverage for scripts, array-index paths, duplicate JSON keys, and trailing tokens.
- Updated the Camel compatibility inventory and module-specific implementation guidance.
- This does not claim JSONata/JOLT/JSONPath support, schema validation, full mapper coverage, or legacy EIP parity. Existing legacy execution remains unchanged.
- Next gate: run the targeted Camel module tests and full repository CI; fix any compilation/runtime failures before marking this capability verified.

### Camel JMS and AMQP Integration IR schema v5 — 2027-01-02

**Status: typed engine-neutral endpoint contracts and focused IR validation tests authored; Maven/CI verification pending. JMS and AMQP execution remain disabled.**

- Added additive `JmsEndpointConfiguration` and `AmqpEndpointConfiguration` records, with bounded destination/address identifiers, policy IDs, delivery semantics, consumer acknowledgement/settlement, durability, concurrency/prefetch and request/reply timeout fields.
- Extended `EndpointDefinition` while retaining source-compatible constructors for schema v1-v4 callers.
- Added schema-v5 validation for required typed configuration, component/configuration matching, role-specific constraints, and rejection of generic broker properties and workflow-supplied secret mappings.
- JMS and AMQP broker addresses, credentials, JNDI/provider options and raw Camel URIs are deliberately excluded. AMQP means AMQP 1.0; RabbitMQ AMQP 0-9-1 is a separate future connector.
- The Camel compiler still rejects schema versions above v4 and does not advertise either component. No transport execution is enabled by this IR increment.

**Next gate:** add tenant-authenticated broker-policy and credential-resolution SPI contracts, integrate them into deployment authorization before side effects, and test policy scoping and secret cleanup before adding Camel JMS/AMQP runtime support.

### Camel Multicast and recipient-list — 2027-01-02

**Status: IR compilation and runtime wiring authored; focused runtime tests authored; Maven/CI verification pending.**

- Added allowlisted `wayang.multicast` and `wayang.recipient-list` patterns to the Camel compiler without changing the engine-neutral IR schema or legacy EIP executor.
- Multicast requires 2–64 unique, declared producer-capable Direct recipients; static recipient-list requires 1–64. Both compile only terminal `wayang.send` branches in declared edge order.
- Added bounded `parallelProcessing`, `stopOnException`, and `timeoutMillis` options. Timeout is capped at 300,000ms. No raw Camel URI, expression, header/body recipient evaluation, custom aggregation strategy, or custom executor is accepted.
- Added runtime tests for actual multicast and recipient-list dispatch and a duplicate-recipient rejection case.
- Updated the Camel compatibility inventory. Fan-out is not atomic or exactly-once; timeout does not imply cancellation of work already running.
- **Next gate:** run `mvn -pl wayang-integration-camel -am test` and the repository's full required CI; inspect test failures and route behavior before treating either pattern as supported for production workloads. Add explicit tests for option validation, partial failures, aggregation semantics, and parallel timeout behavior before expanding the contract.


## Camel production deployment and recovery (2027-01-02)

- [x] Add bounded graceful-shutdown timeout configuration to the Camel Core runtime (default 45 seconds; allowed range 1–300 seconds).
- [x] Document container termination grace-period alignment and the current process-local deployment-state boundary.
- [x] Reuse the existing durable tenant-scoped JDBC deployment store and canonical IR/digest persistence (`wayang.store=jdbc`).
- [x] Gate global startup stale-state marking behind explicit single-instance opt-in; default remains safe for multi-replica deployments.
- [ ] Add runtime-instance leases, expiry detection and fencing before enabling automatic startup reconciliation in multiple replicas.
- [ ] Add provider-aware route reattachment/redeployment policy with idempotency guarantees; never serialize CamelContext internals.
- [ ] Add replica fencing/lease ownership for runtime instances before enabling automatic recovery in multiple replicas (deployment-record optimistic revisions already exist).
- [ ] Add authenticated route health/readiness integration in the hosting service.
- [ ] Add crash/restart, in-flight SIGTERM, forced-shutdown and broker acknowledgement/replay conformance tests.
- [ ] Add recovery/route/inflight/failure metrics and operational alerts.

**Status boundary:** graceful shutdown and JDBC deployment-record persistence are implemented; automatic route restoration, runtime-instance lease fencing, message durability, HA and replay are not. See [Camel Core production deployment and recovery](../architecture/integration/CAMEL-PRODUCTION-DEPLOYMENT-RECOVERY.md).

## Apache Camel — legacy EIP compatibility workstream

**Status:** compatibility guardrails are being added; no legacy executor migration is authorized or implied.

- [x] Keep `WayangEipExecutor` and the existing `EIP_TASK` execution path as the default behavioral authority.
- [x] Add an executable compatibility test that runs a representative legacy filter/map pipeline through `EipLoader` and verifies the current output contract.
- [x] Add fail-closed tests enumerating the legacy pattern IDs that Camel does not yet implement; each must be rejected before Camel route installation.
- [x] Correct the compatibility guard list to the exact 33 case-sensitive `type` identifiers dispatched by `EipLoader`; document canonical rejection IDs and semantic families. This is an executable identifier guard, not schema parity.
- [ ] Build a machine-readable legacy catalog from `EipLoader` and the Studio catalog, including nested-step schemas, fields, defaults, bounds, state requirements and versioned defaults.
- [ ] Add paired legacy/Camel differential fixtures, beginning with stateless filter, transform and map; do not mark a pattern compatible until body, headers, cardinality and failure behavior match.
- [ ] Add explicit state/delivery contracts and differential tests for idempotency, claim-check, aggregation/collect, retry/DLQ and connector acknowledgement boundaries.
- [ ] Add a migration planner with dry-run diagnostics for unsupported or lossy legacy constructs; never rewrite persisted `EIP_TASK` definitions implicitly.
- [ ] Consider an opt-in per-definition Camel execution flag only after the relevant pattern gates pass; retain immediate rollback to the legacy executor.
- [ ] Retire `WayangEipExecutor` only after complete catalog parity, durable-state migration/recovery, release compatibility and production rollback evidence.

See [Legacy EIP Compatibility Contract](../architecture/integration/LEGACY-EIP-COMPATIBILITY.md) and [Camel Adapter Compatibility Inventory](../architecture/integration/CAMEL-EIP-COMPATIBILITY.md).



## Engine-neutral extension and connector SPI — 2027-01-02

**Status: Initial Java SPI authored; Maven and CI verification pending.** This work is deliberately
independent of Apache Camel. Camel remains an optional execution adapter, not the connector API.

- [x] Add versioned extension manifests with stable IDs, semantic versions, extension API versions, Wayang API compatibility intervals, contribution kinds, capabilities and dependency ranges.
- [x] Add immutable deterministic extension discovery/registry with duplicate, compatibility, dependency and cycle validation.
- [x] Add engine-neutral connector descriptors and operation schemas.
- [x] Add tenant-scoped connector configuration, asynchronous invocation/result envelopes, opaque secret references, correlation/idempotency/deadline metadata and lifecycle.
- [x] Enforce tenant equality, operation allowlisting, deadline checks, immutable payload copies and provider-result validation at the connector registry boundary.
- [x] Document ServiceLoader and explicit wiring boundaries, and the distinction between connector providers and execution runtime providers.
- [x] Add architecture documentation requiring that connector SPI, Integration IR, Studio catalog and publisher remain Camel-independent.
- [ ] Run mvn -pl wayang-integration-spi -am test and full reactor verification; resolve all failures before declaring the SPI stable.
- [ ] Add provider conformance test kit for timeout propagation, cancellation, backpressure, idempotency, secret resolution, resource quotas and lifecycle.
- [ ] Add signed artifact provenance, SBOM/license validation, dependency convergence, isolation/classloader policy and trusted installation workflow.
- [ ] Add engine adapter bridge contracts and cross-engine conformance tests for Camel and a native/custom execution provider.
- [ ] Integrate provider descriptors and operation schemas into Studio discovery and publishing dependency-closure analysis.

**Non-goal:** this increment does not claim that in-process ServiceLoader providers are sandboxed, does
not automatically load tenant-selected artifacts, and does not enable automatic retry or parallel
execution for arbitrary connector operations.

See [Engine-neutral connector architecture](../architecture/integration/ENGINE-NEUTRAL-CONNECTOR-ARCHITECTURE.md)
and [Integration SPI README](../../wayang-integration-spi/README.md).



## Agent Builder interoperability over the integration SPI — 2027-01-02

**Status: engine-neutral Agent Tool SPI and REST connector-backed provider bridge merged; real model-loop dispatch and Studio/publisher integration remain open.**

- [x] Add engine-neutral agent tool descriptors with JSON input/output schemas and explicit mutation, idempotency, approval and connector-operation provenance.
- [x] Add trusted invocation context carrying tenant, project, agent, run, actor, approval receipt, deadline and correlation metadata.
- [x] Add native/connector-neutral AgentToolProvider contract and deterministic registry.
- [x] Require an authorization hook before every provider invocation; no permissive default.
- [x] Add defensive payload copying, duplicate-tool rejection, expired-deadline rejection and authorization-order tests.
- [x] Add the runtime adapter from existing `AgentToolBinding` to the tool registry using trusted run context and authorization output (PRs #1816 and #1819); this bridge does not yet replace the live `LlmAgentInvoker` model-loop path.
- [x] Resolve project/tenant connection references through the existing trusted REST authorization service; pass only safe connection/approval metadata to providers, never credential values or model-supplied connection overrides (PRs #1816 and #1819).
- [ ] Add JSON Schema validation, structured error mapping, cancellation and provider deadline conformance.
- [ ] Expose the catalog and schema metadata to Studio Agent Builder and validate selected tools during publish.
- [ ] Add native-tool and connector-backed end-to-end tests through the real Andalus agent runtime.
- [ ] Add publisher dependency-closure tests proving unused tool providers and connector SDKs are excluded.

This increment is an SPI foundation, not a claim of completed Agent Builder interoperability. See
[Agent Builder and connector interoperability](../architecture/integration/AGENT-TOOL-INTEROPERABILITY.md).



## Agent Builder connector runtime bridge — 2027-01-02

**Status: connector provider and REST authorization bridge merged in PRs #1816 and #1819; production composition and Andalus callback integration remain open.**

- [x] Pass safe authorization output from the registry to the selected provider, avoiding duplicate authorization and one-time approval receipt consumption.
- [x] Carry the immutable tool name, project connection reference and trusted approval decision in the invocation context.
- [x] Adapt the existing `AgentToolBinding` to a SPI invocation using a trusted run context; model arguments cannot override connection references.
- [x] Adapt the existing REST authorization service to the SPI and preserve its live project connection, provider, scope, actor-policy and approval-evidence checks.
- [x] Add a direct connector-registry-backed Agent Builder provider; Camel is not required for tool invocation.
- [x] Add mandatory host-supplied JSON Schema validation and a host-owned connector configuration factory boundary.
- [ ] Bind production schema validation, connector type mappings and secret-aware connector configuration factory.
- [ ] Wire the invocation factory and registry into the real Andalus tool callback and test native plus connector-backed tools end to end.
- [ ] Expose the tool catalog to Studio and validate selected tool versions during publish.
- [ ] Verify publisher dependency closure includes only selected tools and connector provider artifacts.

See [Agent Builder and connector interoperability](../architecture/integration/AGENT-TOOL-INTEROPERABILITY.md).

### Remaining Agent Builder model-loop integration gate

**Status: provider bridge exists; the live Andalus tool-dispatch path is not yet proven end to end.** The existing `LlmAgentInvoker` compatibility path and the SPI-backed provider are not yet one production execution path.

- [ ] Add one dispatch adapter at the existing `AgentInvoker` tool-call boundary; do not introduce a second LLM loop or duplicate authorization.
- [ ] Build the SPI invocation context only from trusted run-registry data. Model arguments remain tool payload only and cannot select tenant, project, connection, actor, approval or run identity.
- [ ] Preserve the legacy connector path until native and SPI-backed tool behavior reaches parity.
- [ ] Add model-loop end-to-end tests for non-Camel connector providers and native tools, including approval replay, tenant/project isolation, deadlines, cancellation, cleanup and bounded/redacted output.
- [ ] Expose the same version-pinned tool catalog to Studio and enforce exact operation/connection locks during publication.
- [ ] Verify release dependency closure includes only selected connector-provider and runtime artifacts; do not pull Camel unless the selected provider requires it.

### Tenant-scoped Integration deployment status read — 2027-01-02

**Status: authenticated read-only REST projection and focused authorization/tenant-isolation tests authored; Maven/CI verification pending.**

- Added the dedicated `INTEGRATION_READ` permission and granted it to VIEWER, OPERATOR, DESIGNER and ADMIN roles; explicit JWT/Numu grants continue to use the stable permission enum name.
- Added `GET /api/v1/integrations/deployments/{deploymentId}`. The endpoint resolves the authenticated principal, checks `INTEGRATION_READ` before store access, and performs only a tenant-scoped deployment lookup.
- The response is a narrow status projection: deployment ID, integration identity/version, schema version, lifecycle state, revision and timestamps. It excludes canonical definition JSON, tenant ID, content digest, runtime provider/instance IDs, runtime deployment IDs and failure details.
- The endpoint does not initialize or inspect a runtime and does not mutate/reconcile lifecycle state. Foreign-tenant IDs are indistinguishable from missing IDs.
- Tests cover viewer access, cross-tenant not-found behavior, authorization before store access, invalid IDs and no runtime initialization.
- This does not add list, reconcile, undeploy, invocation or runtime-control endpoints. Reconciliation remains a separate explicit gate.
- Maven and CI verification remain pending; no passing test/build is claimed.


### Explicit authenticated deployment reconciliation — 2027-01-02

**Status: privileged REST operation and focused tests authored; Maven/CI verification pending.**

- Added a separate `INTEGRATION_RECONCILE` capability. It is not implied by `INTEGRATION_READ` or `INTEGRATION_DEPLOY`; ADMIN receives it through the existing all-permissions role.
- Added `POST /api/v1/integrations/deployments/{deploymentId}/reconcile`, deriving tenant identity only from the authenticated principal.
- The endpoint delegates to the existing API-core reconciliation service, which performs tenant-scoped lookup before resolving the configured runtime and only reconciles `UNKNOWN` records.
- Provider inspection is accepted only for an exact persisted provider, concrete runtime instance and runtime deployment identity. Optimistic revision conflicts are not retried or overwritten.
- HTTP responses expose only the outcome and, on success, the new durable state/revision. No tenant, provider, runtime handle, route or canonical definition details are returned.
- Unavailable/unsupported inspection returns 503; unresolved identity/state conflicts return 409; foreign-tenant and missing IDs return the same 404.
- This operation never deploys, undeploys, reattaches or invokes routes. GET remains a read-only persisted snapshot.
- Tests cover exact-instance ACTIVE reconciliation, permission denial, tenant isolation and runtime-instance mismatch. Maven/CI verification remains pending.
### Tenant-scoped JMS and AMQP broker policy SPI — 2027-01-02

**Status: engine-neutral policy and credential lease contracts authored with fail-closed scope validation and focused contract tests; Maven/CI verification pending. Transport execution remains disabled.**

- Added an exact broker-policy request for JMS and AMQP 1.0, including protocol, destination, direction and bounded concurrency/prefetch. AMQP 1.0 is explicitly distinct from AMQP 0-9-1.
- Added an administrator-resolved policy bound to an explicit tenant ID and opaque connection-profile/credential-reference IDs. No broker URL, JNDI value, provider option or secret is accepted from workflow input.
- Added ScopedMessagingBrokerPolicyResolver, which rejects missing tenant context, cross-tenant policy results, destination/protocol/operation mismatches and policy limits wider than requested. Empty results and resolver failures remain denials.
- Added MessagingCredentialResolver and an expiring, defensive-copy MessagingCredentialLease that wipes owned character arrays on close. Implementations must re-authorize tenant ownership of the credential reference; adapters must close leases and wipe temporary copies after client configuration.
- The SPI remains independent of Camel, JMS/AMQP clients and Quarkus. No broker connection or endpoint execution is enabled by this contract increment.

**Next gates:** implement the trusted connection-profile resolver and revocation-aware lease lifecycle; integrate authorization into deployment planning before side effects; then add Camel JMS/AMQP runtime adapters, bounded connection pooling, recovery semantics and real-broker integration tests. Run the full Maven reactor and CI before treating this increment as verified.


### Apache Camel bounded Splitter runtime — 2027-01-02

**Status: implementation and focused runtime tests authored; Maven/CI verification pending.**

- Registered `wayang.splitter` as an executable built-in capability without changing Integration IR schema versions or canonical JSON.
- Compiled BODY, HEADER and TOKENIZE split expressions as a linear route action, with required `maxParts` bounds and strict option validation.
- Wired Camel Split streaming and parallel-processing flags; split parts continue through the existing downstream route actions.
- Added runtime coverage for successful fan-out to the downstream send and fail-closed over-limit input.
- Aggregator remains contract-only. It requires bounded in-memory group/message accounting, correlation isolation, size/timeout completion, cleanup on undeploy and explicit non-durable semantics before runtime enablement.
- No legacy executor migration or semantic parity claim is made.


### Messaging deployment security handoff — 2027-01-02

**Status: implementation authored; CI/Maven verification pending. JMS/AMQP endpoint execution remains disabled.**

- Added a trusted connection-profile contract and resolver. The profile is tenant-bound and contains an opaque provider connection-factory ID, not a workflow-controlled broker URL or JNDI name.
- Added API-core MessagingDeploymentSecurityCoordinator. It checks deployment permission and tenant equality first, then resolves and validates broker policy, connection profile, and credentials in that order. Denials fail closed and later resolvers are not called.
- Added IntegrationDeploymentService.deployMessaging so the security chain completes before the runtime factory is invoked. The runtime factory is the first point allowed to initialize Camel or create broker clients. The authorized handoff closes credential leases on normal, duplicate, and exceptional paths.
- Added revocation-aware MessagingCredentialLease support. A fast, non-blocking guard can revoke/wipe the lease; runtime connection pools must additionally subscribe to the same revocation source to drain already-configured clients.
- Added coordinator and deployment-boundary tests for tenant mismatch, policy/profile denial, resolver ordering, credential cleanup and runtime-factory gating.

**Still open:** production-backed policy/profile/credential resolvers, durable revocation event delivery and pool-drain integration, Camel JMS/AMQP components, connection pooling and recovery, broker integration tests, and a green full Maven/GitHub Actions run.
