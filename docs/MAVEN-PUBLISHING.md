# Maven Publishing

## Scope

The first published Wayang artifact is `wayang-operation-testkit`. Its public API references `ServiceHandler.OperationConnector`, `ServiceHandler.OperationKey` and `ToolOperationDescriptor` from `wayang-runtime`; therefore the test kit cannot be published as an isolated JAR.

Both registry workflows publish the Maven dependency closure selected by:

```bash
mvn -B -pl wayang-operation-testkit -am verify
```

This includes the Wayang parent POM and the runtime's required Wayang modules. It does not publish unrelated Studio, Quarkus REST, Gamelan, Andalus or connector implementation modules unless Maven later reports them as actual dependencies of the selected closure.

The test kit remains consumer-side test support. Consumers must declare `wayang-operation-testkit` with Maven `test` scope.

## Registry targets

| Target | Purpose | Trigger / approval |
|---|---|---|
| GitHub Packages | Organization-scoped artifact distribution | Published GitHub Release; `GITHUB_TOKEN` |
| Maven Central | Public Maven ecosystem distribution | Published GitHub Release, Central feature gate enabled, then manual Central Portal approval |

The root POM provides two independent profiles:

- `github-packages`: selects the GitHub Packages `distributionManagement` repository.
- `publish-central`: attaches source and Javadoc JARs, signs artifacts with GPG, and uploads a Central Portal deployment.

Do not activate both profiles in one Maven invocation. Each target has its own credentials and release workflow behavior.

## GitHub Packages

The workflow `.github/workflows/publish-maven-packages.yml` publishes the selected dependency closure when a GitHub Release is published. It uses the repository-scoped `GITHUB_TOKEN` with `contents: read` and `packages: write`; no long-lived publishing PAT is stored in repository secrets.

The workflow verifies the dependency closure before deployment and enforces that the release tag, with an optional leading `v`, equals the root Maven project version.

### Consumer configuration

Add this repository to a consumer POM:

```xml
<repositories>
    <repository>
        <id>wayang-github</id>
        <url>https://maven.pkg.github.com/andalus-ai/wayang</url>
    </repository>
</repositories>
```

GitHub Packages Maven registry clients must authenticate for Maven package downloads, including when a package has public visibility. For local development, use a GitHub personal access token (classic) with `read:packages` in the consumer's Maven `settings.xml`:

```xml
<settings>
    <servers>
        <server>
            <id>wayang-github</id>
            <username>YOUR_GITHUB_USERNAME</username>
            <password>YOUR_READ_PACKAGES_TOKEN</password>
        </server>
    </servers>
</settings>
```

The `<server><id>` must exactly match the repository ID (`wayang-github`) in the consumer POM. Keep the token outside source control and do not commit a credential-bearing `settings.xml`.

For GitHub Actions consumers, configure Maven credentials through `actions/setup-java` (or an equivalent protected settings setup) and provide a token that has `read:packages` and access to the package. A consuming repository's `GITHUB_TOKEN` can be used only when the package's access settings grant that repository access. Do not assume that same-organization membership alone grants workflow access.

After the first publication, maintainers must review the package's inherited access and visibility in GitHub Packages and explicitly set public visibility if public consumption is intended. Public visibility controls who can access the package, but does not remove the Maven client's authentication requirement. Do not assume a successful upload made the package public.

## Maven Central

The Central job is disabled unless the repository variable `ENABLE_MAVEN_CENTRAL_PUBLISH` is exactly `true`. It is intentionally not enabled by default.

The Central Portal Maven plugin is configured with `autoPublish=false` and `waitUntil=validated`. The workflow therefore uploads a signed deployment and waits for Central validation; it does not automatically publish validated artifacts. A maintainer reviews and approves the deployment in the Central Portal.

### Required repository secrets

- `CENTRAL_USERNAME`: Central Portal user-token username.
- `CENTRAL_PASSWORD`: Central Portal user-token password.
- `MAVEN_GPG_PRIVATE_KEY`: ASCII-armored private signing key.
- `MAVEN_GPG_PASSPHRASE`: signing-key passphrase, provided only through the Maven GPG plugin's environment-variable support.

The matching public GPG key must be published to a public key server and its fingerprint retained for release verification. Never commit signing keys, passphrases, Central tokens or Maven settings containing credentials.

### Required one-time project decisions and setup

1. **License:** the repository already contains `LICENSE.md`, which describes AGPLv3 community use and a separate commercial licensing option. The root POM now declares AGPL-3.0-only and links to the canonical GNU license text while pointing to `LICENSE.md` for the dual-licensing terms. The workflow checks that `LICENSE.md` and POM license metadata are present. Keep these declarations synchronized if the licensing terms change.
2. **Namespace:** the current groupId is `tech.kayys.wayang`, whose reverse-domain prefix corresponds to `kayys.tech`. Register and verify this namespace in the Central Portal using the DNS proof Sonatype supplies, if the project controls that domain. If not, choose a namespace that the project can legitimately verify before the first publication. Do not silently change groupId as a build workaround; Maven coordinates are public compatibility commitments.
3. **Publisher account:** create Central Portal user-token credentials and configure the repository secrets above.
4. **Signing:** create a dedicated release-signing key, upload its public key, store the armored private key and passphrase as repository secrets, and verify the published signatures.
5. **Feature gate:** only after the preceding prerequisites are complete, set `ENABLE_MAVEN_CENTRAL_PUBLISH=true`.

The Central preflight validates the root POM's license, SCM, developer and project URL metadata and checks that the license file and required secrets exist.

## Release safety

- Publish only a non-SNAPSHOT Maven version.
- The release tag must match the root Maven version exactly, optionally prefixed by `v`.
- Run `mvn -B -pl wayang-operation-testkit -am verify` before creating the release.
- Do not overwrite an already published Maven coordinate. Maven Central artifacts are immutable.
- Verify the GitHub Packages dependency graph from a clean external consumer project before declaring the test kit available to plugin authors.
- Manually approve the Central Portal deployment only after checking the artifact set, POM metadata, signatures, source/Javadoc JARs and dependency closure.
- A successful reactor build or GitHub Actions workflow is not evidence that a registry accepted or indexed an artifact. Confirm each registry independently.

## References

- [Sonatype Central Maven publishing](https://central.sonatype.org/publish/publish-portal-maven/)
- [Sonatype Central publishing requirements](https://central.sonatype.org/publish/requirements/)
- [Sonatype namespace registration](https://central.sonatype.org/register/namespace/)
- [GitHub Packages Maven registry](https://docs.github.com/en/packages/working-with-a-github-packages-registry/working-with-the-apache-maven-registry)
