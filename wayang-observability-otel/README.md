# wayang-observability-otel

Optional OpenTelemetry API bridge for Wayang runtime lifecycle events.

## Usage

The host creates/configures its OpenTelemetry SDK and supplies a meter:

```java
Meter meter = openTelemetry.getMeter("tech.kayys.wayang");
RuntimeEventListener listener = new OpenTelemetryRuntimeEventListener(meter);

WorkerProcessRuntimeBootstrap.activate(
    profile, classLoader, componentIds, workerDefinitions, listener);
```

The adapter increments `wayang.runtime.lifecycle.events` with exactly one
attribute: `event.type`. It does not export component IDs, worker IDs, tenant
IDs, workflow IDs, state, or event codes.

The adapter uses the OpenTelemetry API only. It does not depend on or create an
SDK, exporter, global provider, or background thread. The host owns provider
configuration and shutdown. Listener callbacks are synchronous; use a host-owned
bounded asynchronous processor/exporter if export work could block.

This is best-effort diagnostic telemetry, not a durable audit log or trace.
