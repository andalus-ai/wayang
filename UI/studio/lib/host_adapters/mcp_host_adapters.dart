import 'package:wy_agent_plugin/mcp/mcp_host.dart';
import 'package:wy_agent_plugin/mcp/studio_mcp_host.dart';

/// Studio's implementation of the MCP capability host contract.
mcpHostOverrides() => [
      mcpHostProvider.overrideWith(
        (providerRef) => StudioMcpHost(providerRef),
      ),
    ];
