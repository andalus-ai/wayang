# Core Plugin Package Ingestion Boundary Audit

> Status: source audit of the current Wayang mainline. This document records what is implemented and what is not; it does not define an installer API.

## Finding

Wayang does **not currently have a production ingestion path that consumes the Wayang Core plugin-package validator**. The repository has runtime plugin metadata and discovery foundations, but no source-backed adapter that accepts a Core plugin-package archive, validates it, stages the exact validated bytes, installs it, or activates it.

This is an integration gap, not evidence that package validation is unnecessary. Do not close it by treating existing manifest validation or registry construction as archive validation.

## Source-backed responsibilities

| Existing type / mechanism | Responsibility | Explicit non-responsibility |
|---|---|---|
| `PluginManifest` | Validated in-memory v1 plugin metadata | Archive parsing, publisher authentication, signature verification, installation |
| `PluginManifestValidator` | Checks declared component inventory against supplied descriptors | Parsing package archives or authenticating artifacts |
| `PluginRegistry` | Immutable catalog, duplicate ownership checks, dependency checks and deterministic resolution over already-created `PluginPackage` values | Downloading, staging, verifying, extracting, installing, classloading or activating artifacts |
| `WayangExtension` + `ServiceLoader` | Startup/classpath discovery of trusted JVM extensions | Hot installation or untrusted third-party package loading |
| Wayang Core package validator | Non-extracting validation of a Core plugin-package archive and its metadata | Wayang host staging ownership, publisher trust policy, install/activation lifecycle |

The first three responsibilities are visible in `wayang-runtime`; the fourth is the existing runtime extension path. Core package validation is owned by the separate `andalus-ai/wayang-core` repository. No direct dependency or invocation from Wayang's runtime/publishing source tree was found in this audit.

## Trust-boundary consequences

1. A valid `PluginManifest` object is not proof that a package archive is structurally valid or authentic.
2. A `PluginRegistry` entry means a caller supplied a metadata/descriptor object that passed registry consistency and dependency checks. It does not mean an artifact is installed, trusted, or active.
3. Startup `ServiceLoader` discovery assumes build-time/classpath trust. It is not a safe path for installing arbitrary marketplace packages.
4. A future ingestion host must validate and retain one artifact identity: stage the input under host-owned controls, validate the staged artifact, verify publisher/signature and digest policy against those same bytes, and install/activate only that exact artifact. Reopening a mutable source path after validation is not an acceptable hand-off.
5. The Core validator's same-open-channel check protects its own validation pass from path replacement between internal readers; it does not provide immutable storage or protect against concurrent in-place writes. The host must own that subsequent lifecycle boundary.

## Required design before implementation

Do not add an adapter until the host owner and artifact lifecycle are explicit. The design must identify:

- the ingress API and authorization boundary (local file, registry download, or Console distribution);
- package format/schema version and compatibility adapter to the current Wayang v1 `PluginManifest`;
- host-owned staging, byte/size limits, cleanup and immutable/content-addressed retention;
- exact digest binding across validation, signature/provenance verification, storage and installation;
- operator-owned publisher trust, revocation, permissions and tenant policy;
- dependency resolution against installed and available package artifacts;
- installation/activation states, rollback, crash recovery and concurrency control;
- runtime strategy: build-time inclusion, explicitly supported isolated JVM loading, or remote worker deployment;
- audit events and failure taxonomy.

The Core package validator should remain a structural package validator. Publisher trust, policy authorization, durable storage, installation and activation remain host responsibilities.

## Verification scope

This is a source/documentation audit only. No package ingestion implementation, Maven dependency, integration test, or runtime behavior is added by this change. The audit does not claim that third-party package installation is supported.
