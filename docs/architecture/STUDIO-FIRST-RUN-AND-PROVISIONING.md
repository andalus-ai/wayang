# Studio First-Run and Local Runtime Provisioning

Status: implementation contract and staged delivery plan. This document does not claim that desktop process provisioning is already implemented.

## Goals

The first launch of Wayang Studio must guide a new user from an empty installation to a usable workspace without presenting the operational navigation as the primary product experience. Studio must distinguish its authoring UI from the backend services that provide API, execution, integrations and gateway capabilities.

The setup flow is resumable, safe to retry, observable and explicit about what will be installed and started. It must never silently download or execute an unverified binary, overwrite an existing service, or imply that an optional service is required for every workspace.

## Product flow

1. **Welcome** — explain that Wayang is a low-code agent, workflow and integration studio; offer guided setup and an option to connect to an existing environment.
2. **Choose workspace capabilities** — Agent Builder, Integration / ESB (Apache Camel), BPMN / DMN, and BI / Analytics. These are authoring capabilities, not separate deployment topologies. Selecting a capability does not automatically install every possible connector or external dependency.
3. **Choose environment** — (a) Local standalone with Iket Gateway, recommended for an individual developer; (b) Docker Compose, for a reproducible multi-container local environment; (c) Existing / custom environment, including Kubernetes or a remotely managed endpoint. Do not present Kubernetes as a local prerequisite.
4. **Review plan** — show the exact components, versions, download sizes where known, ports, storage locations, permissions and external prerequisites before provisioning. Allow users to go back and change choices.
5. **Provision and verify** — show separate download, integrity verification, configuration, startup and readiness steps for each selected service. Each step has a useful diagnostic and a safe retry path.
6. **Ready** — enter the Studio workspace only after the selected environment's required services are ready. Optional components may remain stopped and clearly marked optional.

A user connecting to an existing environment bypasses local installation and proceeds through endpoint validation and capability discovery. A user may defer setup and use a clearly identified design-only experience where supported; do not disguise missing execution capability as a healthy runtime.

## Deployment profiles

| Profile | Studio-managed components | Gateway | Intended use |
|---|---|---|---|
| `local-standalone` | One local Wayang API/runtime process and only the selected local dependencies | Iket, supervised as a separate process | Individual development and evaluation |
| `docker-compose` | Version-pinned service containers selected by the environment manifest | Iket container | Reproducible local/team environment |
| `existing` | None; Studio connects to a user-managed environment | Existing gateway or direct endpoint as explicitly configured | Remote, Kubernetes and enterprise environments |

The profile name describes how services are operated, not the domain mode selected in step 2. Do not call a single Wayang HTTP service a microservices topology. A future enterprise deployment can split bounded services, but only when each boundary has an implemented contract and independent lifecycle.

Iket is the API gateway for the local and distributed Wayang environment. It is not a workflow engine and must not replace Wayang API services, Gamelan, Andalus or Apache Camel. Studio must integrate against Iket's documented health, configuration and routing contracts; it must not assume undocumented CLI flags, endpoints or configuration formats. Keep the gateway adapter behind a narrow host-owned interface so the Studio UI does not depend on Iket implementation details.

## Provisioning ownership

- **Studio UI** owns the wizard, progress presentation, user choices and actionable diagnostics.
- **A host provisioning adapter** owns privileged operating-system interactions: artifact download, signature/digest verification, process/container lifecycle, port checks, filesystem permissions and shutdown. The Flutter widget tree must not spawn processes or own long-lived child processes.
- **Wayang API** owns authoring and runtime-facing HTTP APIs.
- **Iket** owns gateway routing and gateway policy enforcement.
- **Gamelan** owns durable workflow execution, scheduling, retries, persistence and run lifecycle. Provision it only when the selected runtime profile requires it; never create a competing durable engine.
- **Andalus** owns agent execution and agent capabilities. Provision or connect it only when required by the selected capabilities and supported runtime topology.
- **Apache Camel** owns EIP route execution within the supported Wayang integration runtime. It is not a general-purpose host service that Studio should install independently.

The host adapter must support desktop platforms explicitly. Web builds cannot silently fall back to process execution; they must use a remote environment or a separately installed local host service. Platform support is capability-reported, not guessed from UI platform labels.

## Lifecycle contract

The supervisor exposes a versioned, typed contract with operations equivalent to:

- `inspectEnvironment()` — return host platform, supported deployment profiles, installed component inventory, existing service ownership, available disk, port conflicts and container-runtime availability.
- `resolvePlan(selection)` — return a deterministic plan with component IDs, pinned versions, artifact digests, dependencies, ports, data paths and required permissions.
- `provision(planId)` — execute only a previously reviewed plan; operations are idempotent and return structured progress events.
- `getStatus()` — report desired and observed state per component, readiness, version, process/container identity and last diagnostic.
- `retry(componentId)` — retry only a failed safe operation, preserving already verified artifacts and healthy services.
- `stop()` / `shutdown()` — stop only processes created and owned by this supervisor, in reverse dependency order, with graceful shutdown first.

The supervisor must not kill arbitrary processes merely because they occupy a required port. It reports the conflict and asks the user to resolve it or choose another port. It must not adopt or stop an existing process without explicit, verifiable ownership.

### State model

Use explicit states: `not_inspected`, `inspection_required`, `plan_ready`, `awaiting_consent`, `downloading`, `verifying`, `configuring`, `starting`, `waiting_ready`, `ready`, `degraded`, `failed`, and `stopping`.

Persist a versioned setup record so an interrupted first launch resumes by re-inspecting observed state, not blindly replaying start commands. The record stores selections, pinned component versions/digests, operation state and non-secret paths. Credentials and secret values must never be written to this record or progress logs.

A component is ready only when its own health check succeeds and its declared dependencies are ready. Process creation alone is not readiness. Overall readiness requires every component marked required by the resolved plan; optional failures produce a degraded state with an explanation rather than blocking unrelated authoring features.

### Safe installation and updates

- Resolve artifacts only from configured trusted release sources and immutable versions. Verify signed metadata when available and always verify the expected cryptographic digest before execution.
- Never download `latest` or execute a mutable URL as an installation decision. Never disable TLS verification.
- Show license and permission requirements before consent. Do not elevate privileges implicitly.
- Use per-user writable data and log directories by default; protect configuration and credential files with platform-appropriate permissions.
- Keep artifacts in a staging directory until verification passes; use atomic promotion where supported.
- Apply bounded download sizes, timeouts, retries with backoff and cancellation. Cancellation must leave a recoverable state and must not corrupt an existing installation.
- Keep service versions compatible through an explicit version matrix. Refuse incompatible combinations with a clear explanation.
- Do not overwrite user-managed Docker resources, existing data directories or manually installed services.
- Store credentials in the OS credential store or an approved secret provider; redact tokens, keys and sensitive URL query parameters from diagnostics.

## UI acceptance criteria

- First-run users see a guided setup, not the full administrative navigation as the landing page.
- The wizard shows progress, current step, back/next behavior, cancel/defer behavior and recovery after restart.
- Every deployment choice explains what runs locally, what is downloaded, what requires Docker/Kubernetes, and whether internet access is needed.
- The default choice is clearly recommended but never silently applied before confirmation.
- Service health is visible in a concise status summary; advanced logs are expandable and copyable with secrets redacted.
- After setup, the landing page becomes a product workspace: prominent create-agent / create-workflow / integrate-system actions, recent projects, templates and a small runtime-health summary. Detailed operations remain in their dedicated destinations.
- Existing users with configured endpoints must not be forced through first-run onboarding on every launch.

## Verification gates

Before calling provisioning production-ready, add tests for:

1. Wizard routing, back/next, validation, defer and resume behavior.
2. Profile-to-component dependency resolution and compatibility rejection.
3. Artifact digest/signature mismatch, truncated download, timeout, cancellation and retry.
4. Port conflicts and pre-existing user-managed processes/containers.
5. Startup ordering, dependency health, readiness timeout, crash after start and graceful reverse-order shutdown.
6. Interrupted setup and reconciliation after Studio restart.
7. Secret redaction in persisted state, progress events, errors and logs.
8. Desktop host integration on each claimed platform; web must prove that local process operations are unavailable and remote connection remains supported.
9. Iket contract tests against a pinned supported Iket release, including gateway health and route readiness.
10. End-to-end tests proving the UI does not enter a falsely healthy state when a required backend service is unavailable.

Unit tests and mocked process tests do not establish that Iket, Wayang, Gamelan or Andalus binaries can be downloaded, launched and operated on a user's machine. Keep those verification levels separate in release documentation.

## Current host-adapter increment

The initial desktop host adapter is intentionally **inspection-only**. It detects the host OS/architecture, checks Docker Engine plus the Compose plugin, reads the managed component inventory without trusting malformed entries, and reports supported deployment profiles. It does not download, install, launch or stop anything. Docker probing uses argument arrays without a shell and bounded command timeouts. The host command runner is injectable for deterministic tests.

The Iket release feed must be treated as an architecture compatibility gate, not assumed to support every desktop CPU. At the time this implementation was prepared, the latest published `bhangun/iket` release inspected was `v0.1.2`; its published binaries were `darwin-amd64`, `linux-amd64` and `windows-amd64.exe`. No Apple Silicon / ARM64 asset was listed. Therefore an Apple Silicon host must not receive the amd64 binary by default or rely on implicit Rosetta emulation. Add a native ARM64 Iket release and verify its digest before enabling automatic local Iket provisioning on Apple Silicon. The release asset metadata exposes SHA-256 digests; the installer must pin and verify the exact selected asset digest.

## Delivery sequence

1. Land the typed host-provisioning contract, lifecycle model and deterministic plan resolver with unit/contract tests.
2. Implement platform host adapters and the Iket integration against a pinned, verified release manifest.
3. Add the onboarding wizard and connect it to the host contract; keep the existing shell available after setup and for existing installations.
4. Add Docker Compose and existing-environment adapters with profile-specific tests.
5. Add packaging, signing, platform installers and end-to-end first-run tests before advertising one-click provisioning as generally available.
