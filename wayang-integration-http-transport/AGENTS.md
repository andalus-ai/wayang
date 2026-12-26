# HTTP transport module instructions

- Accept only resolver-issued `ValidatedDestination`; do not accept hostnames or URLs as connect targets.
- TCP must connect to the supplied numeric `InetSocketAddress` only. Never perform a second DNS lookup.
- HTTPS must layer TLS over the already-connected socket, use the approved hostname for SNI, and enable HTTPS endpoint identification.
- Recheck destination expiry immediately before each connection attempt and before returning a connected handle.
- Retry/fail over only across addresses in the same validated answer set and only while that result remains fresh.
- A single-exchange HTTP/1.1 codec is permitted only over `PinnedConnection`: use the fixed `accept`, `content-type`, and `x-correlation-id` request-header allowlist; generate Host/Connection/Content-Length internally; enforce strict origin-form path validation and configured request/response body limits; deny redirects; close the connection after one exchange.
- Reject ambiguous framing, duplicate or non-decimal Content-Length, unsupported transfer codings/extensions, chunk trailers, folded headers, malformed CRLF, informational/upgrade responses, and close-delimited bodies. Bound status/header/chunk lines and aggregate headers.
- Own the supplied connection for the entire exchange, including invalid configuration and request-size failures; every exit path must close it. Generate the HTTP authority from the approved hostname and the actual pinned destination port.
- Do not add arbitrary headers, credentials, cookies, proxy support, connection pooling, automatic retries, or Camel HTTP wiring. Socket SO_TIMEOUT bounds reads. All request writes must pass through `BoundedSocketWriter`: use the configured `Http11WritePolicy`, include admission wait plus write/flush in one monotonic deadline, close the pinned connection on timeout/interruption, and never retry a partially written request. The per-codec semaphore bounds concurrent writer tasks; deployments should share codec instances or provide an appropriately sized policy. A timed-out task must release its permit only when its writer thread actually exits.
- Keep this module free of Camel and Quarkus dependencies. Update the HTTP security ADR and roadmap for changes.
- Add deterministic tests; do not require external network access.
