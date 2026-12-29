# REST API contributor instructions

Follow the repository-root `AGENTS.md` and `docs/AGENTS.md`.

## Authentication and tenant boundaries

- Resolve request identity only through `Principals.current()`; never reconstruct a principal from request JSON, query parameters, path parameters, or caller-selected tenant headers in JWT/local modes.
- Tenant-scoped operations must derive the tenant and actor from the resolved `Principal`.
- For Integration IR deployment, do not accept a tenant field in the REST request. Construct `IntegrationArtifact` with the authenticated principal's tenant and delegate authorization to API Core's `IntegrationDeploymentService`.
- Use the supplier-based deployment overload so permission and tenant checks happen before resolving/initializing a runtime provider.
- Keep Camel, provider implementation classes, endpoint URIs, and invocation handles out of REST contracts and source imports.

## Runtime provider lifecycle

- Select runtime providers only through `IntegrationRuntimeProvider` and the engine-neutral ServiceLoader SPI.
- Keep runtime creation lazy and process-scoped; close the owned runtime during application shutdown.
- Do not silently fall back to another provider when the configured provider is missing or ambiguous.
- The current Camel runtime is in-process and volatile. Do not add tenant-scoped status/undeploy or invocation endpoints until a durable deployment-ownership registry and authorization lookup exist.

## API and tests

- Preserve the stable `ApiException` code/status mapping.
- Bound request validation and map invalid Integration IR/runtime validation to the validation error contract; do not expose engine internals.
- Add focused resource tests proving principal-derived tenant identity, permission denial before provider initialization, malformed/unsupported definitions, and runtime failure mapping.
- Add Quarkus HTTP-level tests before claiming end-to-end transport/authentication verification.
