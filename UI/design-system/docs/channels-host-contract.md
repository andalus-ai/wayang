# Channels host contract

The Channels package owns its UI and the typed `ChannelsHost` port. The
containing application supplies an adapter that maps host-owned API models to
plugin-owned DTOs.

## Contract

- Trigger listing, creation, enable/disable and deletion.
- Published-process choices for trigger configuration.
- OAuth connection listing, creation, authorization URL generation and deletion.
- OAuth DTOs contain metadata and a secret reference only; never token values.
- A webhook secret is returned only from the create operation and is intended
  for one-time display by the UI.

## Boundaries

The plugin must not import Studio providers, repositories, API clients, tenant
state, auth tokens or implementation models. The host adapter retains all
transport and authorization behavior. The backend remains authoritative for
tenant isolation and permission checks.

The port is an integration seam, not a sandbox or authorization boundary.
Missing host composition throws immediately rather than silently returning
empty data or no-op behavior. The provider uses the shared
`requiredHostProvider` factory from `wy_plugin_core`.

For the common missing-host, supplied-host and typed-boundary test pattern,
see [Plugin host contract testing](plugin-host-contract-testing.md).
