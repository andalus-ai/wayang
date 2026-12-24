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


## Publishing and consuming released artifacts

The repository supports two independent distribution targets for the operation test kit:

- **GitHub Packages** (\`https://maven.pkg.github.com/andalus-ai/wayang\`) is the organization-scoped registry. A published GitHub Release triggers the GitHub Packages job.
- **Maven Central** is the public registry. Its job is separately gated by the repository variable \`ENABLE_MAVEN_CENTRAL_PUBLISH=true\`; it uploads a signed deployment for validation but deliberately does not auto-publish it. A maintainer must review and publish the validated deployment in the Central Portal.

The publication workflow builds the test kit with Maven's dependency closure (\`-pl wayang-operation-testkit -am\`). This includes the parent POM and the runtime SPI dependency modules, so the published test-kit POM does not point to an unpublished Wayang artifact. The kit's own JUnit API dependency remains part of the test-support artifact; consumers must keep the test kit itself in test scope.

### GitHub Packages consumer setup

Add the repository to the consumer POM:

\`\`\`xml
<repositories>
    <repository>
        <id>wayang-github</id>
        <url>https://maven.pkg.github.com/andalus-ai/wayang</url>
    </repository>
</repositories>
\`\`\`

For a private package, create a GitHub personal access token (classic) with \`read:packages\` and add a matching Maven server entry. Do not commit credentials:

\`\`\`xml
<settings>
    <servers>
        <server>
            <id>wayang-github</id>
            <username>YOUR_GITHUB_USERNAME</username>
            <password>YOUR_READ_PACKAGES_TOKEN</password>
        </server>
    </servers>
</settings>
\`\`\`

Then add the dependency shown above. If the package is made public in GitHub's package settings, consumers can use it without private-package credentials. The package visibility change is a one-time maintainer action after the first successful publication.

### Release workflow configuration

GitHub Packages uses the repository-provided \`GITHUB_TOKEN\` with \`packages: write\`; no long-lived publishing token is required for the workflow.

Maven Central requires these repository secrets:

- \`CENTRAL_USERNAME\` and \`CENTRAL_PASSWORD\`: Central Portal user-token credentials.
- \`MAVEN_GPG_PRIVATE_KEY\` and \`MAVEN_GPG_PASSPHRASE\`: the release signing key and its passphrase.

The Central job is intentionally disabled unless \`ENABLE_MAVEN_CENTRAL_PUBLISH\` is set to \`true\`. Before enabling it, maintainers must complete the project's license decision and add both a root \`LICENSE\` file and matching \`<licenses>\` metadata in the root POM. They must also register and verify the \`tech.kayys.wayang\` namespace in the Central Portal (or deliberately migrate the published coordinates if that namespace cannot be verified). Do not change groupId as an incidental publishing workaround: it is a public compatibility decision.

Central publication creates a validated deployment with manual approval (\`autoPublish=false\`); it does not silently release an artifact to the public index. The release workflow runs only for a published GitHub Release. Use a non-SNAPSHOT Maven version and a matching release tag.

### Local release dry run

Before creating a release, verify the exact dependency closure:

\`\`\`bash
mvn -B -pl wayang-operation-testkit -am verify
\`\`\`

The registry workflows additionally deploy this same closure. A successful reactor build does not prove registry credentials, namespace ownership, package visibility or publication acceptance.
