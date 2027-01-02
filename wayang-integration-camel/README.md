# Wayang Apache Camel adapter

This module is the Apache Camel Core execution adapter for the engine-neutral Wayang
Integration IR. Camel types and endpoint URI syntax remain private to this adapter.

## Extension capability registry

`CamelExtensionRegistry` is an immutable registry of logical endpoint-component and
EIP-pattern identifiers contributed by `CamelRuntimeExtension` declarations. Registry
construction rejects malformed identifiers and duplicate extension or capability ownership.
The runtime can receive an explicit registry through the three-argument
`CamelCoreIntegrationRuntime` constructor; existing constructors remain source-compatible
and use the built-in registry.

A declaration is not an executable provider. The current compiler and runtime advertise
and accept only the reviewed built-in Direct/File endpoint subset and built-in EIP compilers.
Third-party identifiers are discoverable but are rejected by compiler validation until a
matching typed endpoint-adapter or EIP-compiler provider is implemented and installed.
This fail-closed distinction prevents a declared endpoint from being silently mapped to a
Direct URI or a declared EIP from being advertised as executable when no implementation exists.

## Security boundary

Extensions must not contribute raw Camel URIs, arbitrary Java class names, route-builder
source, scripting, Camel expressions, or unrestricted endpoint options through this registry.
Credentials remain secret references in engine-neutral IR. Executable provider SPIs must
validate tenant scope, configuration schema, provider compatibility, and resource/security
policy before a capability can be enabled.

## Current scope and gaps

- Built-in logical capabilities are registered centrally rather than duplicated between the
  Integration IR catalog and runtime descriptor.
- The registry is immutable and rejects duplicate ownership.
- Runtime descriptor capabilities are derived from executable built-ins, with file consumer
  and producer capabilities gated by operator-provided file storage policy.
- Typed executable extension providers, provider lifecycle/isolation, compatibility manifests,
  and provider-specific integration tests are follow-up work; this registry alone is not a
  general plugin system.

## Runtime shutdown lifecycle

`CamelCoreIntegrationRuntime.close()` publishes `STOPPING`
for active deployments before stopping the Camel context. On successful context shutdown,
the deployments transition to `STOPPED` and the runtime rejects subsequent
deployments. If Camel shutdown fails, deployments still in `STOPPING`
transition to `FAILED` and `close()` throws; callers must
not treat that failure as a completed graceful shutdown.

The Camel shutdown strategy timeout is configurable through
`runtime.shutdown-timeout-seconds` (default 45 seconds; accepted range
1–300 seconds). This is a bounded shutdown wait, not a guarantee that every exchange can
finish: work exceeding the configured timeout may prevent graceful completion. The runtime
does not promise forced cancellation, rollback of external side effects, or exactly-once
delivery during shutdown.
