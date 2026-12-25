# HTTP transport module instructions

- Accept only resolver-issued `ValidatedDestination`; do not accept hostnames or URLs as connect targets.
- TCP must connect to the supplied numeric `InetSocketAddress` only. Never perform a second DNS lookup.
- HTTPS must layer TLS over the already-connected socket, use the approved hostname for SNI, and enable HTTPS endpoint identification.
- Recheck destination expiry immediately before each connection attempt and before returning a connected handle.
- Retry/fail over only across addresses in the same validated answer set and only while that result remains fresh.
- Do not implement redirects, arbitrary headers, request serialization, credentials, HTTP pooling, or request execution in this module.
- Keep this module free of Camel and Quarkus dependencies. Update the HTTP security ADR and roadmap for changes.
- Add deterministic tests; do not require external network access.
