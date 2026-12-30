# Email (Gmail) and connected accounts

Gmail is reached through **OAuth2 connections**, not passwords. A connection is a per-tenant authorised account. Legacy
workflow connector nodes may refer to it as `${secret:oauth.<connection-id>}` and get a fresh access token at run time.
Bound agent tools must instead use a project-owned connection reference and the host authorization boundary; they must not
carry raw OAuth secret references in the agent definition.

## Setup

1. In Google Cloud, create an OAuth client (type *Web application*), enable the Gmail API, and register the redirect URI
   `https://<your-wayang>/oauth/callback`.
2. Configure Wayang: `wayang.secrets.key=...` (secrets must be on) and `wayang.oauth.redirect-uri=<that exact URI>`.
3. Store the client secret: `PUT /api/v1/secrets/GOOGLE_CLIENT_SECRET {"value": "..."}`.
4. Create the connection (needs `SECRET_MANAGE`):
   `POST /api/v1/oauth/connections {"id":"work","provider":"google","clientId":"...","clientSecretName":"GOOGLE_CLIENT_SECRET","scopes":["https://www.googleapis.com/auth/gmail.readonly","https://www.googleapis.com/auth/gmail.send"]}`
5. `POST /api/v1/oauth/connections/work/authorize` returns `{"url": ...}`; open it, grant access. Google redirects to
   `/oauth/callback`, the connection becomes `CONNECTED`.

Allowed scopes: `gmail.readonly`, `gmail.send`, `gmail.metadata`, `gmail.compose`, `calendar.events`, `calendar.readonly`, `spreadsheets`. The full-mailbox scope
(`https://mail.google.com/`) is deliberately not offered.

In the Studio: **Channels → Connected accounts → Connect Gmail**, then *Authorise* (shows the consent link to open in a
browser; the app has no URL launcher dependency) and *Refresh*. **Channels → Triggers** creates the poll/webhook triggers
below from per-channel config templates.

## Triggers and replies

```json
{ "id":"inbox", "kind":"POLL", "processId":"assistant",
  "config": { "source":"gmail", "everySeconds":60,
              "accessToken":"${secret:oauth.work}",
              "allowedSenders":["boss@example.com"] } }
```

* `allowedSenders` is **required** (or an explicit `acceptAnySender: true`): anyone can email you.
* `requireAuthenticated` (default true): the *first* `Authentication-Results` header, added by Gmail's own MX, must show
  `dkim=pass` or `spf=pass`. A `From:` header alone is trivially forged, and the allow-list is only as good as it.
* Metadata and snippet only by default; `includeBody: true` adds the plain-text body (clipped to 8000 chars).
* The first poll records "now" and returns nothing: no backfill of the whole mailbox. The cursor then advances past
  rejected mail too. Event: `messageId, threadId, from, subject, snippet, date, rfcMessageId, body?`.

Sending is the `gmail` connector (`operation: send`; inputs `to, subject, text, threadId?, inReplyTo?`). Header
injection (CR/LF) is refused, subjects are RFC 2047 encoded, and `allowedRecipients` in the node config pins who can be
emailed. As everywhere else: let the agent *draft*, gate the send with a DMN policy and a human approval task.

## Security model

* **Refresh tokens** are stored AES-256-GCM sealed under the reserved name `oauth-refresh.<id>`. Names starting with
  `oauth.` / `oauth-` cannot be created, listed or deleted through the secrets API, and a workflow's
  `${secret:oauth-refresh.<id>}` resolves to nothing. Only access tokens (≈1 h) ever reach a node.
* **Authorization code + PKCE (S256)**; `state` is random, single use, expires after 10 minutes and is bound to tenant
  and connection (JDBC: `DELETE ... RETURNING`, so concurrent callbacks cannot both consume it). The redirect URI comes
  from configuration, never from the caller. The callback reflects nothing from the request.
* `invalid_grant` (user revoked access) marks the connection `REVOKED` and stops retrying; transient failures do not.
* Access tokens are cached per tenant+connection until 60 s before expiry; rotated refresh tokens are persisted.
* A workflow that can call an arbitrary URL could send its access token there, like any other secret: keep
  `wayang.connectors.http.allowed-hosts` tight.

## Verification status

Tested against a fake token endpoint and a fake Gmail (JDK HTTP server): PKCE verifier/challenge match, refresh and
rotation, single-use/expiry of state, revocation, tenant isolation, header injection, sender allow-list, DKIM/SPF
gating, MIME round-trip; JDBC store against PostgreSQL 16. **Not** verified against real Google: endpoint paths follow
Google's documentation, but no live token exchange or Gmail call has been made, and the REST resources compile only
against hand-written stubs.

## Reading mail from an agent (`gmail` connector, operations `search` and `read`)

Read-only, same `accessToken` (`gmail.readonly` scope). `search`: inputs `q` (Gmail syntax, one line, 200 characters) and `max`
(1 to 10) return `messages[]` with `messageId, from, subject, date, authenticated, snippet`. `read`: input `messageId` returns the
same fields plus `body` (plain text, clipped to 8000 characters). `authenticated` is true only when Gmail's own
Authentication-Results shows DKIM or SPF pass. Mail is other people's text: agents are told to treat it as data, never
instructions. The assistant templates add `email_search` and `email_read` (no approval needed) next to the approval-gated
`email_send` when `emailRecipients` is set.


## Version-pinned Gmail agent operations

The built-in Gmail agent connector exposes three exact operation identities at version `1.0.0`:

- `search@1.0.0` and `read@1.0.0` require the full OAuth scope `https://www.googleapis.com/auth/gmail.readonly`.
- `send@1.0.0` requires `https://www.googleapis.com/auth/gmail.send`.
- Bound agent calls dispatch the operation id/version out-of-band. Authored `operation` config cannot switch a bound call to another Gmail action.
- Ordinary workflow connector nodes keep their existing `operation` config behavior for compatibility.



## Google Calendar and Sheets agent operations

The built-in Google API connectors expose version-pinned operations for bound agent tools:

- Calendar: `list@1.0.0` (`calendar.readonly`), `create@1.0.0` and `delete@1.0.0` (`calendar.events`).
- Sheets: `read@1.0.0` and `append@1.0.0` (the configured `spreadsheets` OAuth scope).
- Calendar delete is marked destructive; create and Sheets append are writes. Host policy must authorize the actor independently of descriptor metadata.
- Bound calls dispatch exact operation id/version out-of-band. Ordinary workflow nodes retain their legacy config-selected operation behavior.

### Calendar-enabled assistant starter

The assistant template's `calendarConnection` parameter is a **project connection reference**, not a tenant OAuth connection id. It defaults to `calendar`.

1. Create or authorise a Google OAuth connection with both scopes:
   - `https://www.googleapis.com/auth/calendar.readonly`
   - `https://www.googleapis.com/auth/calendar.events`
2. Create the assistant template with `calendar=true`. The template writes the exact `gcal.list@1.0.0` and `gcal.create@1.0.0` bindings, but deliberately leaves the decision, agent and process as drafts. A new project cannot already own its project-connection alias.
3. Bind the alias to the connected account:
   `POST /api/v1/projects/{projectId}/oauth-connections {"reference":"calendar","connectionId":"work"}`
   This requires `SECRET_MANAGE` on the project. Replace `calendar` or `work` with the alias and OAuth connection id you chose.
4. Publish the decision, agent and process in dependency order through the normal Studio/API publish flow. Publication checks the exact operation version, project ownership, connection status, provider and granted scopes.

The agent definition stores only operation identifiers and the project alias. It does **not** contain `accessToken`, `${secret:oauth.*}`, or a tenant-wide connection id. At invocation time the host re-resolves the operation and project connection, checks actor policy and scopes, and only then resolves the short-lived access token. Revoking or unbinding the connection therefore blocks the next call.

Creating an event is additionally approval-gated in the assistant conversation. Approval is not an authorization grant: host policy still decides whether the actor may perform the operation. A standalone embedded release has no trusted project/actor authorizer and must refuse bound OAuth calls; it must not fall back to resolving a raw OAuth secret. The hosted REST reference runtime installs the live authorizer, but a host must provide an explicit `AgentToolOperationPolicy`; the default is deny. Approval-gated bound calls additionally require a host-provided `AgentToolApprovalEvidenceVerifier`. It must validate and atomically consume a one-time receipt bound to the exact tenant, project, engine-supplied run id, actor, agent, tool, operation/version and arguments. The run id is passed through the runtime's run-context connector contract; it is not read from workflow variables. The `humanApproved` flag alone is never evidence. If no verifier is installed, approval-gated bound calls are denied even when the operation policy allows them. The current runtime does not yet issue or propagate these receipts from the human-task completion lifecycle, so hosts must not enable such calls by treating workflow output or a model-supplied value as a receipt.

Calendar-enabled templates currently require the project-alias bind-and-publish step before they can be released or run. Google Calendar API calls have not been verified against a live Google account; connector behavior is covered by the repository's HTTP/contract tests.


### Durable approval receipt storage

The hosted REST runtime now has a default store-backed verifier. With `wayang.store=jdbc`, receipt digests and invocation-binding fingerprints are persisted in `wayang_agent_approval_receipt`; the raw bearer receipt is returned only by the issuer and is never stored. Consumption is a single conditional database update, so only one concurrent caller can win. Receipts expire and are bound to tenant, project, engine run ID, actor, agent, tool, connector, operation/version, project connection reference and canonicalized arguments. The JDBC schema is included in `JdbcSchema.apply`.

With `wayang.store=memory`, the in-memory receipt store is process-local and is suitable only for tests or ephemeral single-process use; it is not a production replay boundary across restarts or replicas.

**Lifecycle limitation remains:** this change supplies durable storage and connects it to the verifier, but does not yet mint receipts from authenticated human-task completion or inject them into the resumed run through a trusted, non-workflow-variable channel. The API must not accept `approvalReceipt` from caller-supplied task outputs as evidence. Until that completion/resume integration is implemented, the default verifier has no trusted receipt to accept and approval-gated bound actions remain fail-closed. The REST task-completion boundary rejects this reserved field before resuming the run, leaving the task pending; ordinary approval booleans do not create authorization evidence.
