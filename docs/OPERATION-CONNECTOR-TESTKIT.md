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

Replace the illustrative connector, inputs, expected route and request probe with the real connector fixture. The example is not a substitute for a working fake transport or payload assertions.

For operations that legitimately issue multiple requests, use the overload with `expectedRequestDelta`. It verifies the final observed request; connector-specific tests should also assert important earlier requests such as search parameters or pagination calls.

## Required companion assertions

The shared kit keeps provider-specific expected values under the connector author's control, while standardizing how they are asserted. Use `assertDescriptorMetadata` with an exact map keyed by operation id/version to verify access level, required OAuth scopes, idempotency and side-effect classification. The expected map must cover every descriptor exactly once. A production-ready connector suite must also:

1. Verify every advertised id/version has exactly one descriptor and vice versa.
2. Exercise every operation with a deliberately conflicting mutable selector.
3. Assert request count and expected API method/route; assert relevant intermediate requests for multi-request operations.
4. Prove unsupported ids and versions fail before external I/O.
5. Review expected OAuth scopes, access classification, side-effect classification and idempotency against actual provider semantics, then assert the reviewed values with `assertDescriptorMetadata`.
6. Test request validation, payload mapping, error handling, timeout behavior and secret redaction.
7. Preserve legacy `call(config, inputs)` behavior where ordinary workflow-node invocation is supported.

The kit does not grant authorization, validate OAuth token ownership, or replace the host's live invocation authorization policy.

## Current adoption

- Google Calendar and Sheets conformance tests use the contract.
- Gmail search, read and send conformance tests use the contract, including the two-request search path.
- Gmail, Calendar and Sheets metadata expectations are asserted through `assertDescriptorMetadata`, which checks exact operation coverage and the access/scope/idempotency/side-effect tuple.
- The helper is a public class in a dedicated Maven artifact, not a package-private helper under `wayang-connectors/src/test`.
- The test-kit module has its own negative and edge-case JUnit coverage for descriptor parity, metadata matching, dispatch probes, invalid inputs and fail-before-I/O behavior.
- External extension adoption and remote Maven publication remain separate release/distribution tasks. A reactor build does not prove remote publication.


## Artifact distribution

The test kit is published through the two registries described in [Maven Publishing](MAVEN-PUBLISHING.md). Keep this artifact in Maven `test` scope. A published GitHub Release triggers the GitHub Packages deployment; Maven Central publication is separately gated and requires maintainer approval in the Central Portal.
