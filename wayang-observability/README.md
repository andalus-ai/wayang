# wayang-observability

Optional, vendor-neutral in-process runtime lifecycle counters.

## Combining observers

A runtime host can combine this collector with the optional OpenTelemetry
adapter (or another listener) without adding telemetry dependencies to
`wayang-runtime`:

```java
RuntimeLifecycleMetrics metrics = new RuntimeLifecycleMetrics();
RuntimeEventListener telemetry = new OpenTelemetryRuntimeEventListener(meter);
RuntimeEventListener listener = CompositeRuntimeEventListener.of(metrics, telemetry);
```

The composite invokes observers in registration order and isolates an
observer's `RuntimeException`, allowing subsequent observers to receive the
event. Callbacks are synchronous; expensive export work belongs on a
host-managed bounded queue.
