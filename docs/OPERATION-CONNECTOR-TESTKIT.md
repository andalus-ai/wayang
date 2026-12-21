# Operation Connector Test Kit

## Purpose

`wayang-operation-testkit` provides reusable JUnit 5 assertions for implementations of `ServiceHandler.OperationConnector`. It lets built-in and external connector modules share minimum conformance checks without depending on the implementation module `wayang-connectors`.

The artifact is test support only. Consumers must declare it with Maven `test` scope; it must never become a runtime dependency of Wayang, a generated application, or a published connector's production dependency graph.

## Maven dependency

For a connector module built with the Wayang parent:

```xml
<dependency>
    <groupId>tech.kayys.wayang</groupId>
    <artifactId>wayang-operation-testkit</artifactId>
    <version>${wayang.version}</version>
    <scope>test</scope>
</dependency>
```

Use the same Wayang version as the runtime SPI. The test kit depends on `wayang-runtime` for the operation SPI and `junit-jupiter-api` for assertions. Neither dependency is introduced into a connector's production graph by the test-scope declaration.

## Minimal contract test

```java
import java.util.Map;
import org.junit.jupiter.api.Test;
import tech.kayys.wayang.testkit.OperationConnectorContract;

class ExampleConnectorContractTest {
    @Test
    void advertisedOperationIsPinnedAndObservable() throws Exception {
        var connector = new ExampleConnector(fakeTransport);
        var descriptors = ExampleConnector.toolOperations();
        OperationConnectorContract.assertDescriptorParity("example", connector, descriptors);

        Map<String, Object> config = Map.of(
                "baseUrl", fakeServer.baseUrl(),
                "operation", "delete"); // deliberately conflicts with the requested operation

        OperationConnectorContract.assertPinnedDispatch(
                connector, "read", "1.0.0", config, Map.of("resourceId", "sample-1"),
                "GET", "/resources/sample-1", requestCounter::get,
                () -> new OperationConnectorContract.Request(lastRequest.method(), lastRequest.uri()));
    }
}
```

The example is illustrative: replace the connector, inputs, expected route and request probe with the real connector fixture. It is not a substitute for a working fake transport or payload assertions.

For operations that legitimately issue multiple requests, use the overload with `expectedRequestDelta`. It still verifies the final observed request; connector-specific tests should additionally assert important earlier requests (for example, search query parameters or pagination calls).

## Required companion assertions

The shared kit intentionally keeps transport- and provider-specific policy out of its API. A production-ready connector suite must also:

1. Verify every advertised id/version has exactly one descriptor and vice versa.
2. Exercise every operation with a deliberately conflicting mutable selector.
3. Assert request count and the expected API method/route; assert relevant intermediate requests for multi-request operations.
4. Prove unsupported ids and versions fail before any external I/O.
5. Review descriptor OAuth scopes, access classification, side-effect classification and idempotency against the provider's actual API semantics.
6. Test request validation, payload mapping, error handling, timeout behavior and secret-redaction behavior relevant to that connector.
7. Preserve legacy `call(config, inputs)` behavior where the connector supports ordinary workflow-node invocation.

The kit does not grant authorization, validate OAuth token ownership, or replace the host's live invocation authorization policy.

## Current adoption

- Built-in Google Calendar and Sheets operation tests use the contract.
- Built-in Gmail search, read and send operation tests use the contract, including the two-request search path.
- The contract helper is a public class in a dedicated Maven artifact; it is no longer a package-private helper under `wayang-connectors/src/test`.
- External extension adoption and publication to a remote Maven repository remain separate release/distribution tasks. A successful reactor build verifies module integration, not external artifact publication.