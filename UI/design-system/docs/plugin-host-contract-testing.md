# Plugin host contract testing

This guide defines the minimum conformance pattern for plugin-owned host
contracts. It complements the feature-specific API documentation; it does not
replace feature-level behavior or widget tests.

## Contract ownership

Keep capability contracts narrow and owned by the package that consumes them.
The shared `wy_plugin_core` layer supplies only
`requiredHostProvider<T>(contractName)`, which standardizes fail-fast
composition. It is not a service locator and does not register implementations.

| Capability | Contract owner | Host implementation |
|---|---|---|
| Cross-cutting navigation, messages, confirmation and copy | `wy_plugin_core` — `StudioHostServices` | Studio composition root |
| Feedback operations and feedback DTOs | `wy_feedback_plugin` — `FeedbackHost` | `StudioFeedbackHost` |
| Trigger and OAuth operations and channel DTOs | `wy_internal_plugin` — `ChannelsHost` | `StudioChannelsHost` |
| MCP catalog operations and MCP DTOs | `wy_agent_plugin` — `McpHost` | `StudioMcpHost` |

Do not merge these feature-specific ports into `StudioHostServices`. Do not
add generic repositories, API clients, tenant context, credentials,
authorization bypasses or arbitrary key-based lookup to the shared package.

## Required provider pattern

A contract declares its provider with the shared public package entry point:

```dart
import 'package:wy_plugin_core/wy_plugin_core.dart'
    show requiredHostProvider;

final exampleHostProvider =
    requiredHostProvider<ExampleHost>('ExampleHost');
```

The host application overrides the provider at its composition root. A
missing override throws a descriptive `StateError`; production code must not
silently fall back to empty collections, no-op mutations or global state.

## Minimum contract tests

Every feature contract package should test both sides of composition:

1. **Missing host:** reading the provider without an override throws
   `StateError` and identifies the missing contract.
2. **Supplied host:** overriding the provider returns the exact adapter/fake
   supplied by the test.
3. **Typed boundary:** representative DTOs cross the contract without leaking
   Studio repository or transport types.
4. **Capability behavior:** exercise representative reads and mutations,
   including one-time secret handling or other sensitive lifecycle behavior
   where relevant.
5. **Failure behavior:** verify errors are surfaced to the feature rather than
   converted into success-shaped defaults.

Use `ProviderContainer` for provider-level contract tests and
`ProviderScope`/widget tests for composition and UI lifecycle behavior.
Always dispose containers with `addTearDown(container.dispose)`. Keep fakes
inside the owning package's tests; do not publish production fake adapters.

## Studio composition tests

Studio owns concrete adapters and their registration. Test that the
application-level scope supplies every required capability provider and that
adapters map host models to plugin DTOs correctly. These tests may depend on
Studio providers and repositories; plugin package tests must not.

## Security and lifecycle

These contracts are integration seams, not sandboxes or authorization
boundaries. The backend remains authoritative for tenant isolation and
permissions. Do not expose auth tokens or tenant selectors to plugin widgets.
A one-time webhook secret may be returned only from its creation operation
and must not be persisted in a general-purpose DTO. OAuth DTOs contain
references/metadata, never token material.

## Review checklist

- [ ] Contract is owned by the consuming capability package.
- [ ] Provider uses `requiredHostProvider` and has a meaningful contract name.
- [ ] Host adapter is implemented and registered by the containing app.
- [ ] Plugin-facing DTOs are stable and do not expose host implementation types.
- [ ] Missing-host and supplied-host tests exist.
- [ ] Sensitive values are not exposed beyond their intended one-time flow.
- [ ] Public barrel exports the intended contract and DTOs.
- [ ] No plugin imports Studio implementation files or another plugin's internals.
- [ ] Feature documentation links to this conformance guide.
