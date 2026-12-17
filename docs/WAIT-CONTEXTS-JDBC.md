# JDBC wait contexts

`JdbcWaitContexts` implements the runtime `WaitContexts` contract with shared relational storage. Use it with `JdbcWaitRegistry` and the native wait adapter to make continuation data visible across instances. **This alone does not make completion safe under concurrent workers**: ticket/context lifecycle operations are currently separate and there is no durable completion claim. See [Wait lifecycle consistency](WAIT-LIFECYCLE-CONSISTENCY.md) before enabling multi-instance completion.

## Schema

Apply `wayang-store-jdbc/src/main/resources/wayang/schema-wait-registry.sql` to the shared PostgreSQL database. The schema now includes:

- `wayang_wait`: pending wait tickets.
- `wayang_wait_context`: the continuation data required to complete a parked node, and its time limit (`expires_ms`, epoch milliseconds, null = none). The column is added with `ADD COLUMN IF NOT EXISTS`, so applying the script upgrades a table created before limits existed.
- `wayang_wait_context_guard`: a singleton row used to serialize global capacity checks.
- `wayang_buffered_message`: messages delivered before a matching wait exists.

Keep the wait registry and context tables in the same database and provision them together. The guard row is initialized by the schema script; do not delete it while the store is active.

## Wiring

The application supplies both stores through its existing runtime composition:

```java
DataSource dataSource = /* shared PostgreSQL DataSource */;
WaitRegistry registry = new JdbcWaitRegistry(dataSource);
WaitContexts contexts = new JdbcWaitContexts(dataSource);
```

Pass `registry` to the Wayang components and pass `contexts` to `WayangRuntime.useNativeWaits(contexts, signaller)`. The JDBC module deliberately does not create a DataSource, select a tenant, or couple the Gamelan adapter to a specific persistence provider.

## Limits and security

The default global limit is 10,000 contexts and the maximum serialized context is 1,000,000 characters. The constructor accepts a smaller or larger positive context-count limit where the deployment needs a different bound. Oversized contexts are rejected; values are never truncated.

A context contains node configuration and workflow variables. Treat the table, database backups, replication stream, and diagnostic exports as sensitive run data. Apply database encryption/access controls and tenant-scoped access at the application boundary. The table is keyed by the opaque wait token; it is not an authorization boundary.

## Time limits

A node with a `timeout` gives its wait that limit in `native` mode (see `DEPLOYMENT-MODES.md`): the engine fails the node when it passes, and Wayang's periodic sweep asks `expiredTokens(now)` for the contexts whose limit is due and drops their tickets. `JdbcWaitContexts` answers from `expires_ms` (oldest first, at most 1,000 per call, so a long outage is worked off over several sweeps). Without the column the store would report nothing as expired and a timed-out wait would keep its ticket.

## Recovery and cleanup

A context must be retained while its corresponding wait ticket is pending. Completion/cancellation code must remove both records only after the engine has accepted the completion/failure signal. Reconciliation should detect orphaned ticket/context rows after interrupted cleanup; do not add a blind TTL that could delete a still-pending continuation.

The current implementation does not provide an atomic ticket-plus-context claim/acknowledgement lifecycle, durable completion lease, or cross-instance signal deduplication. Do not interpret shared visibility as multi-instance completion safety. File-backed wait contexts remain single-host oriented.

`JdbcWaitContextsIT` runs against the PostgreSQL schema when `WAYANG_TEST_JDBC_URL` is configured. It covers store recreation, cross-instance visibility, replacement, removal, capacity, and oversized payload rejection.
