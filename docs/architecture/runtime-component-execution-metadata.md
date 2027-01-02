# Runtime component execution metadata

## Status

Implemented in the component-dispatch path; runtime integration tests and CI verification are pending.

## Contract

`ExecutionMetadata` is the operational context channel for component executors. It carries tenant, environment, correlation and idempotency identity separately from business inputs and component configuration.

The workflow variable names are explicit:

| Variable | Metadata field |
| --- | --- |
| `wayang.tenant` | `tenantId` |
| `wayang.environment` | `environment` |
| `wayang.correlationId` | `correlationId` |
| `wayang.idempotencyKey` | `idempotencyKey` |

Only these reserved variables are promoted. Arbitrary workflow variables, payloads and credentials are not copied into metadata. A reserved variable with a non-string value is rejected instead of silently discarded. Blank strings are treated as absent.

`NodeRunner` constructs metadata at the component-dispatch boundary. Legacy `DomainHandler` execution is unchanged. Retry, timeout, persistence, cancellation and idempotency enforcement remain runtime/engine responsibilities; the metadata field is context, not proof that a component has implemented deduplication.

## Verification

Focused unit tests cover reserved-field extraction, normalization, rejection of malformed types, and immutable attributes. The Maven test suite and CI have not yet been run for this change.
