# Canonical Integration Intermediate Representation

**Status:** Initial Java model and graph validator authored; Maven execution and CI verification are pending.

Wayang owns a versioned engine-neutral Integration IR shared by Studio, validation, packaging, and execution adapters. Apache Camel is the selected EIP runtime; a future Camel adapter compiles this IR into Camel routes. Camel implementation classes and syntax are not part of the model.

The initial model contains integration identity/schema version, logical endpoint component IDs and endpoint roles, non-secret properties and secret references, route graphs with logical EIP pattern IDs, directed transitions, governed condition identifiers, destination references, bounded retry/dead-letter policy, runtime allowlists, and stable validation issue codes.

Cycles are allowed for loop patterns. Validation checks reachability from each route start; it does not assume every route is a DAG. Endpoint IDs, pattern IDs, and route IDs are validated for uniqueness and references are checked. Source/destination endpoint roles are enforced.

Security: endpoint IDs and pattern IDs are logical identifiers, not Camel class names. Properties are not raw endpoint URIs. Secret material is represented only by SecretReference(provider,key). Conditions are identifiers, not executable source strings. Runtime adapters must reject unsupported options and capabilities.

Not yet defined: stable JSON schema, canonical JSON serializer, expression language, schema registry, transaction contract, Camel compiler, and runtime adapter. Existing EIP execution remains untouched until parity tests justify migration.

Focused JUnit tests are authored for valid/cyclic graphs, allowlist rejection, missing references, endpoint direction constraints, and unreachable nodes. No Maven build, test, or GitHub Actions result is claimed.
