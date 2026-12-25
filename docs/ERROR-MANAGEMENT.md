# Wayang Error Management (WEM)

**Status: agreed architecture / planned implementation.** This document defines the target contract. It is not evidence that the current backend or Flutter client already implements it. The current API guide still documents the legacy `{code,message,details}` response; migration must be additive or versioned and contract-tested.

## 1. Goals

WEM gives failures a stable identity across Java backend services, Flutter Studio, REST/WebSocket/gRPC transports, capability packs, plugins, generated runtimes and remote engine boundaries. It separates machine-readable identity from transport status, technical diagnostics and user-facing language.

Non-goals: replacing Gamelan's durable run/retry lifecycle, replacing Andalus agent error semantics, introducing a second observability platform, or exposing internal exceptions to Studio users.

## 2. Ownership boundaries

| Area | Owner | Wayang responsibility |
|---|---|---|
| Workflow definitions, validation, compilation and publishing | Wayang | Define platform codes and map failures to user operations |
| Durable run state, scheduling and retries | Gamelan | Preserve Gamelan source identity; add workflow/node context |
| Agent execution | Andalus | Preserve agent source identity; add invocation context |
| Connector / plugin operation | Connector or plugin | Validate and sanitize contributed definitions and error data |
| User-facing messages and recovery UX | Wayang Studio | Localize and present errors contextually |

Cross-engine adapters must preserve source identity. A wrapper may add its own code only when the wrapper itself fails; it must not erase a meaningful upstream code. Retry ownership remains with the engine/component that owns the operation and its side effects.

## 3. Code format and governance

Core Wayang codes use:

```text
WYG-{DOMAIN}-{NUMBER}
```

Examples: `WYG-WFLO-001`, `WYG-PLUG-002`, `WYG-PUBL-001`. Domain segments are uppercase stable abbreviations; numeric allocation is centrally managed and zero-padded. A code's meaning is immutable. Retired codes remain reserved forever.

Initial domain allocation (catalog inventory is a later implementation task):

| Domain | Responsibility |
|---|---|
| AUTH | Authentication and authorization |
| USER | User and account |
| PROJ | Projects and workspaces |
| AGNT | Agent authoring and invocation |
| WFLO | Workflow definitions and validation |
| NODE | Node and component configuration/execution |
| PLUG | Plugins and capability packs |
| INTE | Integrations and connectors |
| BPMN | BPMN documents and semantics |
| DMN | DMN decisions and evaluation |
| EIP | Enterprise integration patterns |
| FILE | File and artifact handling |
| IMPO / EXPO | Import and export |
| PUBL / DEPL | Publishing and deployment |
| VALD | Shared validation |
| CORE | Cross-domain API failures where the legacy exception carries no reliable domain context (for example generic not-found/conflict) |
| SYST | Unexpected platform/system failures |

Do not allocate codes by guessing the next number in feature code. A registry change must include owner, meaning, category, default severity, default HTTP mapping where applicable, retry guidance, localization keys, deprecation status and compatibility tests.

### Extension namespaces

Plugins must not claim the reserved `WYG` namespace. An extension namespace is assigned to a verified publisher or package identity by the host registry; the exact wire syntax is to be finalized with the registry implementation. Namespace claims are authenticated/authorized, collision-checked and immutable. Removing a plugin does not erase historical error records or make its identifiers available for reuse. Unknown extension codes remain parseable and safely displayable by clients.

## 4. Categories, severity and retry semantics

Category describes the failure class; severity describes operational impact. They are independent of HTTP status.

| Category | Typical examples |
|---|---|
| VALIDATION | Invalid document, schema or field |
| AUTHENTICATION | Missing, invalid or expired identity |
| AUTHORIZATION | Principal lacks permission |
| NOT_FOUND | Tenant-scoped resource absent |
| CONFLICT | Revision/state/idempotency conflict |
| BUSINESS | Domain rule prevents operation |
| INTEGRATION | External connector or remote service failure |
| EXECUTION | Agent, node or workflow operation failed |
| INFRASTRUCTURE | Database, storage or network dependency failure |
| INTERNAL | Unexpected application failure |

Severity values: `INFO`, `WARNING`, `ERROR`, `CRITICAL`. Retryability is advisory metadata, not permission to retry. Retry decisions require operation idempotency, side-effect state, deadline, retry budget, backoff and engine ownership. Do not add a Wayang retry loop around Gamelan-managed workflow attempts.

## 5. Target API envelope

The target is RFC 9457 Problem Details-inspired, with Wayang extensions:

```json
{
  "type": "https://wayang.dev/problems/workflow-validation",
  "title": "Workflow validation failed",
  "status": 422,
  "detail": "The workflow contains invalid configuration.",
  "instance": "/api/v1/definitions/process/loan/validate",
  "code": "WYG-WFLO-002",
  "category": "VALIDATION",
  "severity": "ERROR",
  "retryable": false,
  "traceId": "trace-id",
  "correlationId": "request-id",
  "timestamp": "2026-12-19T10:00:00Z",
  "errors": [
    {
      "field": "nodes[2].configuration.endpoint",
      "code": "WYG-NODE-003",
      "messageKey": "errors.WYG-NODE-003.message"
    }
  ]
}
```

This is illustrative, not the current wire format. The final JSON Schema must define required/optional fields, bounds, nullability and extension behavior. Do not include raw stack traces, exception class names, SQL, credentials, access tokens, internal hostnames, filesystem paths, secret values or sensitive workflow payloads. Public `detail` and field messages must be safe for the intended audience. Technical causes belong in protected diagnostics correlated by trace ID.

### Transport mapping

- **REST:** map domain/application failures centrally to appropriate HTTP status and the stable code. Keep status and code independent.
- **WebSocket:** retain the existing frame envelope for compatibility; add stable code and bounded safe metadata additively or through a negotiated protocol version.
- **gRPC:** use semantically appropriate gRPC status codes and structured status details/metadata for the stable code; do not mechanically translate HTTP status values.
- **Generated runtime:** carry the same stable contract and code registry version used by the compiled artifact; runtime execution must not require Studio or Console to resolve an error.

## 6. Backend design

The intended backend responsibilities are separated by concern, not prescribed as a mandatory package tree:

- **Definition/catalog:** immutable code definitions and registry validation.
- **Domain/application errors:** typed failures carrying a code and safe structured parameters, not preformatted transport responses.
- **Transport mapping:** centralized REST/WebSocket/gRPC translation at the boundary.
- **Diagnostic context:** trace/correlation IDs, tenant-safe operation context, source engine/plugin and bounded cause chain.
- **Extension SPI:** validated plugin/capability-pack error definitions.

Avoid a giant global exception class or a single enum that every plugin must modify. Core may use generated constants or typed definitions; extensions register through a validated provider contract. Keep transport and Quarkus dependencies out of neutral domain modules. Preserve original causes internally; redact before logging or returning data. Unknown exceptions map to a safe generic public error and a trace identifier.

## 7. Flutter design

The frontend parses transport responses once into a typed, transport-independent error model. It must support the current legacy `{code,message,details}` format during migration and the target WEM envelope. Unknown codes, malformed payloads, empty bodies, timeouts and non-JSON proxy errors must degrade safely.

Presentation policy:

| Context | Presentation |
|---|---|
| Field/configuration violation | Inline field or node diagnostic |
| Recoverable background action | Snackbar or non-blocking banner |
| Blocking user decision / destructive conflict | Dialog with explicit next action |
| Workflow/node execution failure | Run timeline and node inspector |
| Developer/administrator diagnostics | Permission-gated Error Inspector |

Resolve user-visible text from localization keys and safe parameters; never assume server-provided exception text is appropriate UX copy. Provide actionable recovery only when the action is valid for the current state. Do not automatically retry non-idempotent operations.

## 8. Registry and generated artifacts

The canonical registry is machine-readable and schema-validated. A future implementation may organize source files by domain, for example:

```text
contracts/errors/
  schema/error-definition.schema.json
  core/auth.yaml
  core/workflow.yaml
  core/plugin.yaml
  core/publishing.yaml
  extensions/<publisher>/<package>.yaml
  generated/java/
  generated/dart/
  generated/docs/
```

This is a proposed layout, not a claim that these files exist. Generate Java/Dart definitions, localization key inventories and reference docs from the same source. CI must fail on duplicate codes, invalid namespace ownership, malformed definitions, changed meanings, missing localization coverage and generated-file drift. Generated files are never edited manually.

## 9. Security, privacy and observability

- Treat plugin, connector and remote worker error payloads as untrusted. Bound strings, collection sizes and nested cause depth; sanitize control characters and redact secrets.
- Do not let tenant-controlled values become unbounded metric labels. Keep high-cardinality trace/correlation identifiers in logs/traces, not metric dimensions.
- Ensure trace/correlation IDs are propagated across asynchronous and remote boundaries without allowing callers to spoof trusted identity or tenant context.
- Error reporting must not block or alter workflow execution. Telemetry failure must not replace the original operation result.
- Diagnostics and stack traces require appropriate operator permissions and retention controls.
- Never log full request/response payloads by default.

## 10. Verification and rollout

1. Inventory current exception types, mappers and all transport error frames before changing behavior.
2. Publish schema and legacy compatibility fixtures; verify current behavior first.
3. Add backend mapping tests for known, unknown, malformed and unexpected failures.
4. Add Flutter parser/localization/presentation tests for legacy and target envelopes.
5. Add cross-engine preservation tests for Gamelan, Andalus, connectors and remote workers.
6. Add security tests for secret redaction, oversized fields, malformed extension definitions and tenant isolation.
7. Add code registry uniqueness, deprecation and generated-artifact reproducibility checks.
8. Roll out additively; only remove legacy fields or formats through an explicit API/protocol version and migration window.

No build or test is claimed by this architecture document. Track implementation and evidence in [ROADMAP.md](ROADMAP.md), and keep the current API contract in [API.md](API.md) accurate.


## 11. Verified implementation inventory (2026-12-19)

The current default-branch source has the following concrete behavior. This section records observed implementation, not the target design above.

- **Core:** `wayang-api-core/.../ApiException.java` exposes the legacy `ApiException.Code` enum, where each value carries an HTTP status. The exception carries a message and a list of string details. Existing constructors, factories and enum values are compatibility-sensitive.
- **REST:** `wayang-api-rest/.../ApiExceptionMapper.java` maps that exception to the legacy `{code,message,details}` body and uses the code's HTTP status.
- **gRPC:** `WayangGrpcService` independently maps each `ApiException.Code` to a gRPC status. Some invalid-JSON paths create gRPC status exceptions directly rather than a Wayang semantic error.
- **WebSocket:** `WsSession` replies with `{id,ok,error}`, where `error` is currently a plain string. The generic exception fallback has been changed to the fixed safe message `Request could not be processed`; the legacy frame shape is preserved. A regression test for malformed frames was added but has not yet been executed.
- **Flutter:** `UI/studio/lib/features/api/api_client.dart` parses only `code`, `message` and `details`. It also creates client-origin `TIMEOUT` and `UNREACHABLE` errors. These must remain distinguishable from server catalog codes. Existing API-client and hint tests establish legacy behavior that must stay green.
- **Management client:** `ManagementApiException` has its own code/status model and derives retryability from HTTP status. It is a separate client boundary and should not become a second canonical server catalog.

### Compatibility and remediation decisions

1. Do not remove or rename `ApiException.Code`, its constructors, its factories, or the existing legacy REST fields as part of the first WEM increment.
2. Introduce the semantic WEM identity and metadata in transport-neutral core; map it to REST, gRPC and WebSocket at their boundaries.
3. Keep transport status mapping independent per transport. HTTP status is not the canonical error identity.
4. WebSocket's unexpected-exception fallback is now sanitized; next add structured WEM error data while retaining legacy frame fields.
5. Treat Flutter timeout/network failures as client-origin errors and parse both legacy and WEM server payloads.
6. Add focused REST, gRPC, WebSocket and Flutter compatibility tests before changing emitted contracts.

The source inventory is partial: this pass inspected the core exception, REST mapper, gRPC service, WebSocket session, Flutter API client/tests and management-client exception. It did not yet trace every domain exception or every Gamelan/Andalus/connector adapter. No application source changes or build/test execution are claimed by this audit.


## 12. Compatibility tests added

The REST module now contains focused tests for the current legacy REST mapper contract and the current gRPC status mapping:

- `ApiExceptionMapperCompatibilityTest` verifies HTTP status, JSON content type and the exact legacy `code/message/details` fields for representative validation and not-found failures.
- `WayangGrpcErrorMappingCompatibilityTest` verifies the mapping for every existing `ApiException.Code` value and preserves the current gRPC status description.
- `WayangGrpcService.status(ApiException)` is package-local static to permit direct tests in the same package; it is not a new public extension point.

The WebSocket generic-exception fallback is also sanitized and has a regression test. These tests are committed but have not been run here. They record current compatibility behavior; they do not yet establish the target WEM envelope or complete cross-transport conformance.


## 13. Transport-neutral core model (2026-12-19)

The first additive core types now exist in `wayang-api-core` under `tech.kayys.wayang.api.error`:

- `WemErrorCode` validates the stable identifier shape. Validation is not allocation; code ownership and immutable meaning remain governed by the registry.
- `WemErrorCategory` and `WemErrorSeverity` are transport-independent classifications.
- `WemError` captures code, category, severity, advisory retryability, localization message key, timestamp, optional trace/correlation IDs and a bounded list of field errors. It intentionally excludes HTTP/gRPC status, arbitrary detail strings and throwable/stack-trace data.
- `WemFieldError` enforces bounded field and localization-key values.
- `LegacyApiExceptionAdapter` is an additive bridge covering all current `ApiException.Code` values. It maps to safe localization keys and does not copy legacy message/details into the new model.

The legacy adapter uses `CORE` identifiers for generic not-found/conflict cases where the old exception does not contain enough domain context, and `SYST` for system/infrastructure cases. These IDs are provisional compatibility allocations and must be checked into the canonical registry before being treated as permanent public catalog entries. The old exception API and all transport payloads remain unchanged.

`WemErrorModelTest` adds unit coverage for syntax validation, bounded immutable metadata, complete legacy enum mapping and advisory retry metadata. Tests have been committed but not executed in this environment. Registry generation, transport serialization, localization resources and Flutter parsing remain future work.


## 14. Canonical registry v1

The canonical machine-readable registry is now contracts/errors/registry.json, governed by contracts/errors/schema/error-registry.schema.json. Registry v1 records the nine provisional identifiers used by LegacyApiExceptionAdapter, plus the initial domain ownership inventory. Codes are object keys so their identity is explicit and JSON duplicate keys can be rejected by the validator.

Run python3 tools/wem/validate_registry.py to validate the registry using only the Python standard library. The validator rejects duplicate JSON object keys, malformed code syntax, mismatched or undeclared domains, invalid category/severity/status values, duplicate localization keys, invalid status/retry metadata and malformed deprecation replacements. The same command is now part of the Java CI job.

The JSON Schema describes the structural contract for tooling. The validator enforces cross-field rules that ordinary JSON Schema constraints cannot conveniently guarantee here. Neither the schema nor the validator can independently prove that a code's historical meaning was not changed in a later commit: reviewers must treat existing meanings as immutable and require a new identifier for changed semantics. Retired identifiers remain present and reserved. Registry v1 does not yet generate Java/Dart constants or localization files; those remain a follow-up increment.

The defaultHttpStatus and defaultRetryable fields are defaults for boundary guidance, not universal transport behavior or authorization to retry. Extension publishers cannot allocate WYG identifiers.

## Registry-driven Java and Dart catalogs

The canonical registry now generates two committed metadata projections:

- Java: `wayang-api-core/.../error/WemErrorCatalog.java`
- Flutter: `UI/studio/lib/features/api/generated/wem_error_catalog.g.dart`

Run `python3 tools/wem/generate_catalogs.py` after editing the registry. The generator first invokes the registry validator, sorts codes deterministically, and writes both projections. Use `python3 tools/wem/generate_catalogs.py --check` to perform a non-mutating drift check. CI runs the validator and drift check before the Java build.

The Java `LegacyApiExceptionAdapter` now selects the existing legacy-to-WEM code mapping and resolves category, severity, retryability and localization key from the generated catalog. This removes duplicated metadata from the adapter without changing its public method signatures or any REST, WebSocket, gRPC or Flutter wire format.

The Flutter catalog is consumed by the additive `WayangApiException` parser for metadata enrichment. Registry HTTP status and retryability remain advisory metadata, not a retry policy.

Added Java catalog lookup/immutability coverage in `WemErrorCatalogTest` and standard-library Python renderer tests in `tools/wem/test_generate_catalogs.py`. CI now runs those Python tests as well as registry validation and generated-file drift checking.

**Verification status:** GitHub source inspection is complete. Two local smoke tests against the deterministic renderer logic passed (ordering/repeatability and Dart metadata projection); this did not execute the checked-in script against the repository files. Maven tests, the checked-in Python unittest suite, Flutter analyzer/tests and GitHub Actions have not been executed in this editing environment; do not treat the CI integration as a passing result.

## Flutter compatibility parser

Studio now has an additive typed model in `UI/studio/lib/features/api/wem_api_error.dart`. `WayangApiException` retains its existing positional constructor, status/code/message/details fields, predicates, hints and legacy parsing behavior, while exposing optional structured metadata through `wemError` and convenience getters.

The parser accepts both the existing `{code,message,details}` response and an RFC 9457-inspired response using `detail` or `title`, plus WEM `category`, `severity`, `retryable`, `messageKey`, `traceId`, `correlationId`, `timestamp` and bounded `fieldErrors`. When a registered code omits optional metadata, it enriches the error from the generated Dart catalog. The actual HTTP response status remains authoritative; registry defaults do not trigger automatic retries.

Unknown codes remain representable and do not fail parsing. Malformed/non-JSON bodies retain the status-based fallback. Field diagnostics are limited to 50 entries and validated before exposure. The parser remains presentation-neutral. `WemErrorPresentation` provides a locale-callback seam: registered message keys are resolved first, then the legacy server message is retained as a compatibility fallback. Field errors use translated keys or a generic safe sentence; untranslated keys are never displayed. The view model exposes severity, retryability, bounded field messages, legacy detail lines and a trace/correlation reference without choosing a snackbar, dialog or inspector widget.

Flutter tests cover legacy compatibility, structured metadata, catalog enrichment and malformed bodies. CI already runs `flutter analyze` and `flutter test` for Studio; this increment does not claim those commands have run locally.


## Flutter WEM presentation adapter

`UI/studio/lib/features/api/wem_error_presentation.dart` adds a UI-neutral presentation model. It accepts a `WemMessageResolver` callback so the Studio shell can bind the current locale without introducing a second localization framework or coupling the API layer to generated localization classes. Repository inspection for this increment found no configured Flutter `gen-l10n` setup or localization resource files, so no locale catalog is claimed.

Resolution order is:

1. Resolve the registered top-level `messageKey` through the supplied locale callback.
2. If unavailable, retain the existing legacy/server message for compatibility.
3. If both are empty, use a generic safe title/message.
4. Resolve each field message key; if unavailable, show a generic field validation sentence, never the raw key.

The adapter exposes a title, message, severity, advisory retryability, immutable field errors, legacy detail lines, actionable hint and trace/correlation reference. Its `displayMessage` formats the message, details, hint and support reference for existing operation-error surfaces. The Workspace import/export/release operations now use this model for caught API errors, preserving their current inline error placement while adding structured diagnostic context. It does not expose a privileged Error Inspector. Callers retain responsibility for choosing presentation based on interaction context and authorization.

Tests cover translated top-level and field messages, legacy fallback, untranslated-key safety, empty-message fallback and formatted operation output. The Workspace operation surfaces are the first consumers; other screens remain on their existing helpers. The locale callback is an integration seam, not evidence that Studio-wide localization or all existing error surfaces have been migrated.


## 10. Studio form field mapping (incremental)

The Flutter presentation model exposes exact field-name matching for form integrations. A form must declare the aliases it owns (including any supported JSON Pointer form); it must not attach a nested or unknown server field to a similarly named control. Unmatched errors remain available through the general error presentation. The Projects create/rename dialog is the first migrated form: local name checks remain authoritative for immediate feedback, and server field errors are displayed beside the name input when the server uses an accepted name alias. This is a client integration only; it does not imply that the backend currently emits WEM field errors.


### Configuration form integration

The Configuration dialog now uses the shared exact field matcher for its key and value inputs. It accepts explicit aliases for the setting key (key, name, config.key) and value (value, config.value), keeps local validation intact, and displays unmatched server errors at form level. This is a Studio-only integration; it does not assert that current backend endpoints emit WEM field errors.


Forms must preserve unclaimed field errors as form-level feedback even when other fields were mapped successfully. The shared presentation model exposes unmatched field messages for this purpose. The Projects dialog and Configuration dialog use this behavior; the latter maps key and value errors independently.


## 11. Release preview error presentation (incremental)

The repository's `WayangRepository.planRelease` remains the owner of `POST /api/v1/projects/{id}/release/plan`. A focused Studio repository test now verifies that structured publisher validation metadata (including WEM code, trace/correlation IDs, retryability and field errors) survives this request boundary as `WayangApiException`. This proves API-client/repository propagation, not widget wiring: the current tree still has no identified caller connecting `planRelease` to `ReleaseCenterPanel`.


The Studio release-center preview surface accepts an optional `WemErrorPresentation` alongside its legacy plain-text error. When supplied, the panel labels the failure explicitly as **Release preview failed**, presents the safe message, severity, field diagnostics and trace/correlation reference, and displays retryability as server metadata only. It does not start a retry and does not imply that deployment or activation was attempted.

The existing `error` string remains supported for callers that have not migrated. The structured `failure` input is an additive view seam; the current repository audit did not find a release-plan controller wiring this widget to a typed API exception. Therefore this change does not claim end-to-end WEM propagation from the preview endpoint. Deployment failures must use a separate operation state and presentation surface when a deployment workflow is introduced or integrated.


## 12. Release-center integration audit — 2026-12-21

A repository-wide Studio tree/navigation audit found that `ReleaseCenterPanel` is currently an unmounted widget: it is not referenced by an active screen or shell builder. The shell's platform navigation registers Configuration and Workspace, but no Release destination. The `WayangRepository.planRelease` and `downloadRelease` methods exist, and the repository-boundary test verifies structured preview metadata, but neither method is currently driven by the release-center panel. Consequently, the optional `failure` property is a tested presentation seam only, not an end-to-end integration.

The Release destination is now mounted through the existing platform navigation composition and remains available in all Studio authoring modes. `ReleaseScreen` owns project selection, preview-plan state and archive-generation/save state. It calls `WayangRepository.planRelease`, converts structured preview failures through `WemErrorPresentation`, and passes them to `ReleaseCenterPanel`. Archive generation calls `downloadRelease` and saves the returned bytes through a testable `ReleaseArchiveSaver` boundary (the production default delegates to `FilePicker.platform.saveFile`). Cancellation is not reported as success. The screen now renders an explicit empty-project state instead of a non-functional empty selector. The panel displays archive-generation failures separately from preview failures. Focused mounted-screen tests cover structured preview failure, archive-generation failure, empty projects and save cancellation. These tests are authored but have not yet been reported passing by CI.


## 13. Mounted Release screen and operation separation — 2026-12-21

`UI/studio/lib/features/release/screens/release_screen.dart` is now the Studio-owned request/state boundary. The shell registers a Release destination and the platform section catalog exposes it. The screen loads projects through the existing `projectsProvider`, starts preview through `WayangRepository.planRelease`, clears stale preview state when project/form inputs change, and converts `WayangApiException` preview metadata through `WemErrorPresentation`.

Archive generation is a separate action: it calls `WayangRepository.downloadRelease`, then passes the returned bytes to the platform save adapter using the publisher-provided plan filename. The adapter is injectable for deterministic cancellation/success-path tests; production still uses `FilePicker.platform.saveFile`. Empty archive responses and generation/save failures are shown in a separate download-error slot; a cancelled save dialog does not emit a success message. This is archive generation, not deployment or activation.

Preview results are bound to the exact project ID and serialized form submitted to the plan endpoint. A project/form change invalidates the preview; an in-flight response from an obsolete input revision is ignored. Archive generation reuses the captured project/form snapshot instead of current mutable form state. The project fallback path also invalidates the previous plan.

The publisher's `ReleaseService.Plan.bundleSha256` is the exported workspace-bundle digest, not the generated ZIP digest. The ZIP endpoint separately returns `X-Wayang-Release-Sha256`; Studio computes SHA-256 over the received archive bytes and compares it with that response header before opening the save dialog. A malformed or mismatching supplied digest blocks saving. If the header is absent (older/alternate publisher), Studio currently proceeds without client-side digest verification; deployments that require integrity enforcement must ensure the publisher returns this header. This check detects accidental or in-transit byte mismatch; it is not a substitute for verifying the publisher's release signature.

Focused widget tests now cover digest match (through the cancellation path) and mismatch blocking, in addition to preview/archive error separation. Test execution and Flutter analysis remain pending CI; do not treat authored tests as passing until a completed run confirms them.


### Release archive publisher signature verification

Studio verifies the Ed25519 signature returned by the release ZIP endpoint before saving a signed archive. The backend contract signs the UTF-8 statement `wayang-release-v1:<lowercase SHA-256 hex of the exact ZIP bytes>`; it does not sign the raw ZIP bytes directly. The key ID is the first 16 lowercase hex characters of SHA-256 over the DER-encoded X.509 SubjectPublicKeyInfo public key. The response headers are `X-Wayang-Release-Signature-Ed25519` (base64 signature) and `X-Wayang-Release-Key-Id`.

Trust is independent of the response: Studio never accepts a public key supplied by the same download response as a trust anchor. Operators configure a JSON map of key IDs to base64 X.509 DER public keys at build time with `WAYANG_RELEASE_TRUSTED_KEYS`, for example `--dart-define=WAYANG_RELEASE_TRUSTED_KEYS='{"<key-id>":"<base64-x509-der>"}'`. The verifier recomputes each key ID from its DER bytes and rejects mismatches or unsupported key encodings. `WAYANG_REQUIRE_RELEASE_SIGNATURE=true` makes unsigned archives fail closed. This flag defaults to false for compatibility with publishers that have not enabled signing; in that mode unsigned downloads are visibly marked as unverified.

A signature with an unknown key ID, malformed metadata, or an invalid signature blocks the save dialog. A valid signature must verify against a configured trusted key. SHA-256 response-header verification remains a separate byte-integrity check and does not establish publisher identity. If the digest header is absent, the UI says so and does not claim that archive integrity was checked. Trust-key rotation requires shipping the new public key in the Studio build before or alongside the server signing-key rollout. The server must retain the corresponding private key outside Studio and never expose it in response headers.

Focused tests cover valid signatures, altered archive bytes, unknown keys, incomplete metadata and unsigned responses, plus the mounted release-download flow. Flutter analyzer/test execution is not claimed until CI completes successfully.
