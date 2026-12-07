# MCP host contract

The MCP plugin owns its UI, catalog DTOs and `McpHost` capability contract.
Studio provides `StudioMcpHost`, adapting its existing repository and API
client to the plugin-facing DTOs.

The contract covers server listing, detail retrieval, preview, creation,
refresh and deletion. Authentication, tenant context, transport, permission
checks and persistence remain inside the host/backend. The plugin receives
only catalog metadata and never receives a repository, API client or token.

The provider fails fast when the containing application has not supplied an
adapter. This is a composition contract, not a sandbox or authorization
boundary; backend authorization remains authoritative.
