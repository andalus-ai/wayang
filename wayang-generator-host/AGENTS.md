# Generator Host Contributor Instructions

These instructions apply to `wayang-generator-host/` only. Follow the repository-root `AGENTS.md` and the focused [publishing/generator guidance](../docs/agent-guidance/30-publishing-and-generators.md) and [security/runtime guidance](../docs/agent-guidance/50-security-and-runtime.md).

## Module boundary

- Keep this module framework-neutral. Preserve its current Java baseline and dependency contract; do not add Quarkus, CDI, Mutiny, Studio, runtime plugin loading or container-vendor dependencies without an explicit architecture decision.
- This module owns trusted host-side package verification/storage primitives and immutable package snapshots. It does not own provider execution, the sandbox implementation, release publishing or workflow execution.
- A verified package store is not an execution sandbox and a verification receipt is not executable authorization or publisher-trust proof.

## Security invariants

- Never load provider classes or provider JARs in the Wayang control-plane JVM.
- Do not expose backing store paths, host paths, credentials, inherited environment, arbitrary commands or resolved secrets to provider-controlled code or worker payloads.
- Stream package bytes under configured limits; recompute digest and byte count; publish only after exact receipt match; reject symlinked store paths; use atomic publication and private snapshots.
- Rehash snapshots at handoff. The final sandbox adapter must independently recheck the digest at the execution boundary.
- Provider execution must fail closed unless a real OS/container isolation backend establishes every required control and returns independently verified effective-policy attestation. Never fall back to an in-process classloader or ordinary child process.
- Keep package storage, attempt staging and sandbox execution as separate trust boundaries. A writable staging directory is not a sandbox.
- Do not serialize host filesystem paths into sandbox launch requests, protocol payloads, provider configuration, logs or diagnostics.

## Change discipline

- Preserve public contracts and compatibility constructors unless the change explicitly requires a breaking revision; document compatibility impact.
- Keep filesystem operations bounded, symlink-safe and resistant to partial publication. Cleanup failures must remain observable and must not silently authorize reuse.
- Add tests for size limits, digest mismatch, byte-count mismatch, symlink/path attacks, atomic publication, snapshot immutability, cleanup and failure behavior.
- Do not claim OS/container isolation, provider execution readiness or end-to-end generation from unit tests of store primitives.

## Verification

- Run the focused module tests: `./mvnw -pl wayang-generator-host -am test`.
- Run relevant parent verification when changing shared contracts or dependency management.
- Inspect the effective dependency tree when changing the POM; confirm this module remains framework-neutral.
- Report exact commands and results. If the repository wrapper, toolchain or dependencies are unavailable, state that explicitly.
