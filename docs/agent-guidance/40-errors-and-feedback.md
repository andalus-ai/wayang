# Errors And Feedback

> Extracted from the former root `AGENTS.md`. These are repository agent instructions; update the relevant section here rather than growing the root index.

## Wayang Error Management (WEM)

- Treat `contracts/errors/registry.json` as the canonical source for core error IDs; never hand-allocate or reuse a `WYG` code.
- Preserve the legacy API `{code,message,details}` contract unless an additive/versioned transport change is explicitly approved and contract-tested.
- Keep error identity, HTTP status, category, severity, retry guidance, localization keys and presentation separate.
- Do not expose stack traces, SQL, secrets, tokens, internal hostnames/paths or sensitive workflow payloads in user-facing errors.
- In Studio forms, map server field errors only through explicit field-name aliases. Do not attach nested/unknown server fields to a similarly named input; keep unmatched failures visible in the general form error.
- Configuration forms with multiple inputs must map each server field through explicit aliases and keep unmatched server errors visible as form-level feedback. Do not overload one field's inline error slot with unrelated server failures.
- When a form maps one or more field errors inline, preserve every unclaimed field error as form-level feedback; do not suppress unmatched validation failures.
- Retry metadata is advisory; Gamelan/Andalus/connectors retain ownership of actual execution retries.

## Wayang Error Management (WEM)

- Treat error identity as a stable, versioned platform contract shared across backend APIs, Flutter Studio, generated runtimes where applicable, capability packs, plugins and remote workers. The canonical design is `docs/ERROR-MANAGEMENT.md`; update it whenever the contract changes.
- Keep error code, HTTP status, category, severity, retryability and presentation separate. HTTP status is transport semantics, never the error identity. Never derive a stable code from exception class names or message text.
- Core-owned codes use `WYG-{DOMAIN}-{NUMBER}` (for example `WYG-WFLO-002`). Allocate codes centrally, document ownership and meaning, and never reuse a retired code. Do not mint codes ad hoc in feature code.
- Keep backend and Dart implementations independent. Generate language-specific constants/models and documentation from the canonical machine-readable registry/schema when that pipeline is introduced; do not create handwritten competing catalogs.
- Preserve source error identity when translating across Wayang, Gamelan, Andalus, connectors, plugins and remote workers. Add a bounded cause/operation chain as diagnostic metadata; do not replace an upstream code with a generic wrapper code unless the failure genuinely originates in the wrapper.
- Map expected domain/application failures centrally at transport boundaries. Unexpected failures receive a safe generic public error code and a trace/correlation identifier; retain causes only in protected diagnostics.
- Public responses and logs must not disclose stack traces, SQL, secrets, access tokens, internal hostnames, filesystem paths, raw credentials, or sensitive workflow payloads. Sanitize and bound all untrusted plugin/worker error fields.
- Retry advice is not retry authority. Retry only at the owning execution layer, with idempotency, deadline, attempt budget and side-effect semantics considered. Do not add a Wayang retry loop that competes with Gamelan or a connector's declared retry policy.
- Frontend presentation is contextual: field errors inline, non-blocking recoverable errors as snackbar/banner, blocking decisions as dialogs, and technical diagnostics in a permission-gated inspector. Resolve user messages through localization keys; never display raw exception text as UX copy.
- Plugins/capability packs may contribute namespaced definitions through a validated registry. Reject duplicate codes, invalid metadata and unauthorized namespace claims; preserve historical records after plugin removal. Plugin errors must not collide with core codes.
- Contract changes require schema/compatibility fixtures, backend and frontend parser tests, sanitization/security tests, documentation and roadmap updates. Do not claim WEM is implemented merely because this policy or a type exists.

## Wayang Error Management registry rules

- The canonical WEM registry is `contracts/errors/registry.json`; its contract is `contracts/errors/schema/error-registry.schema.json`.
- Allocate Wayang-owned identifiers only by adding an entry to the registry in the same change that introduces its behavior. Never reuse or silently change a code's meaning; retired identifiers remain reserved.
- Keep the identifier's domain segment equal to the registry entry's `domain`. Declare domains before use and assign a responsible owner.
- Keep Java, Dart, localization and documentation artifacts generated from this registry once generators are introduced; do not maintain parallel handwritten catalogs.
- Run `python3 tools/wem/validate_registry.py` after registry edits. The validator is dependency-free and rejects duplicate JSON keys, invalid identifiers, undeclared domains, duplicate localization keys, malformed metadata and invalid deprecation replacements.
- A registry entry's default HTTP status is transport guidance only. It does not make HTTP status the canonical error identity or authorize retries.
- Extension publishers must not allocate `WYG` identifiers. Their namespace and ownership contract is separate from this core registry.

## WEM generated catalog rules

- Treat `contracts/errors/registry.json` as the sole source of truth for registered WEM definitions.
- Regenerate Java and Flutter catalogs with `python3 tools/wem/generate_catalogs.py`; never edit generated files by hand.
- Run `python3 tools/wem/validate_registry.py` and `python3 tools/wem/generate_catalogs.py --check` before submitting WEM changes.
- The generated catalogs are metadata projections, not permission to change transport contracts or retry ownership. HTTP defaults remain transport guidance; Gamelan/Andalus/connector owners decide retry execution.
- Keep generated Java and Dart output deterministic and committed. A registry change without regenerated artifacts must fail CI.


## Release-preview integration boundary

Do not describe the release-center widget as an active Studio flow until it is mounted from the navigation and a real request owner calls `WayangRepository.planRelease`, maps `WayangApiException` to `WemErrorPresentation`, and passes the result to the widget. Keep preview-plan failures separate from archive-generation failures; archive generation is not deployment. Preserve the legacy widget error input while migrating callers, and test the mounted screen/controller path rather than only the repository boundary.


The Release destination is now mounted by the Studio shell and is a common navigation section retained in every authoring mode. Its screen owns project selection, preview state, and archive-generation state; preview `WayangApiException` values are mapped through `WemErrorPresentation`. Keep archive-generation/save errors in the separate download feedback slot. A user cancellation in the native/browser save dialog is not a successful save and must not produce a success notification. The panel's legacy preview `error` input remains supported.


- Keep the production archive-save implementation behind the `ReleaseArchiveSaver` boundary so cancellation and platform outcomes can be tested without invoking native dialogs. Preserve `FilePicker.saveFile` as the default implementation unless a platform-specific adapter is intentionally selected.
- Render a clear empty-project state and do not expose a disabled-looking release form when no projects exist.
- Test cancellation separately from generation failure; cancellation is neutral and must not emit success or failure feedback.

- Bind a release preview to the exact project ID and serialized form submitted to `planRelease`. Any project/form change invalidates the plan; ignore late responses for an obsolete input revision. Generate the archive using the captured preview inputs, never whatever mutable form happens to be current later.
- Do not compare `ReleasePlan.bundleSha256` with ZIP bytes: it identifies the exported workspace bundle. Verify ZIP bytes against the `X-Wayang-Release-Sha256` response header from the archive endpoint. Reject malformed/mismatching supplied digests before invoking the save adapter. Treat the check as conditional when the header is absent, and do not confuse it with publisher signature verification.
