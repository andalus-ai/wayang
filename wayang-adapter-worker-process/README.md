# Worker Process Component Adapter

This opt-in adapter bridges the shared `wayang-core` local worker-process transport to Wayang's existing `ComponentExecutor` SPI.

## Ownership

- `wayang-core` owns the versioned worker protocol, JSONL framing, process supervision, handshake, invocation and cancellation primitives.
- `wayang-runtime` owns `ComponentExecutor`, component catalog resolution, workflow mapping and retry policy.
- This adapter owns the translation between those APIs. It does not resolve packages, choose implementations, install artifacts, or add another retry loop.

The module is included only by the `wayang-core` Maven profile. It is not part of the default runtime dependency set.

## Configure one exact component binding

`WorkerProcessComponentBinding` is operator-owned configuration. It binds one Wayang component/version to an exact worker ID, capability/version and implementation ID. Startup fails unless the worker handshake advertises that exact binding.

The binding also declares two explicit allowlists:

- `allowedInputNames`: top-level `ExecutionRequest.inputs` keys permitted to cross the process boundary. An empty set sends no inputs.
- `allowedContextAttributes`: optional metadata attributes permitted in the worker context. Tenant and correlation identifiers are handled separately; `traceparent` is validated and forwarded only when allowlisted.

The adapter deliberately does **not** forward `ExecutionRequest.configuration`, the serialized plan node, the full workflow variable map, environment, or arbitrary metadata. This avoids accidentally sending resolved credentials and unrelated workflow state. A future secret-broker integration must use scoped handles, not raw secret values.

Inputs and outputs use the worker protocol's typed-value envelopes (`type`, `schemaVersion`, `value`). Payload references are rejected on output until a payload broker is available; the adapter does not pretend it can dereference them.

## Invocation and failure mapping

- Successful typed outputs become `ComponentExecutionResult.Completed`.
- Contract/authorization rejections become `Rejected`.
- Known worker failures become `Failed`.
- Transport failures after dispatch become `Failed(..., retryable=false)` with an explicit unknown-outcome message.
- Worker retry advice is honored only when the exact implementation advertises idempotency **and** the request has an idempotency key. The adapter never retries; Gamelan/runtime policy remains authoritative.
- Worker error messages and raw diagnostics are not copied into workflow outputs.

This first adapter uses synchronous `ComponentExecutor.execute`. The Core cancellation handle is not wired into the synchronous SPI; cancellation propagation requires a separate runtime execution-lifecycle contract.

## Build

The adapter requires the `wayang-worker-process` artifact from `andalus-ai/wayang-core`. The CI workflow checks out the current worker transport branch and installs its modules before building this opt-in profile:

```bash
mvn -B -Pwayang-core -pl wayang-adapter-worker-process -am verify
```

The temporary CI branch pin must be moved to the merged Core branch/release when the worker-process PR stack is merged and versioned.
