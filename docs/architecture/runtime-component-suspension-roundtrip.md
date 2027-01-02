# Component suspension compatibility

## Status

Source change and focused integration tests authored; Maven and CI verification pending.

## Contract

The component result SPI represents a suspended execution as a resume token plus a details map. The legacy BPMN runtime has a richer `WaitTicket`: in addition to token, node ID, kind and informational payload, it carries optional timer deadline, awaited message name and message correlation key.

The compatibility bridge now serializes those optional fields into reserved suspension-detail entries:

- `dueAt`: `java.time.Instant`
- `messageName`: string
- `correlationKey`: string

The component dispatch boundary restores those values into the original `WaitTicket`. Invalid types are rejected as a non-retryable component execution failure rather than silently losing scheduling or correlation semantics. Missing optional values remain null, preserving compatibility with existing wait tickets.

## Verification coverage

`ComponentSuspensionRoundTripTest` drives an actual `NodeRunner` component dispatch through `ComponentExecutorCatalog` and `DomainHandlerExecutorAdapter`. It verifies both a message wait with a timer deadline and a legacy wait without optional scheduling fields.

The test source has been added, but Maven and GitHub Actions have not yet been run. This is not yet evidence of durable persistence/recovery: the engine still owns storage, lease, delivery and resume lifecycle.
