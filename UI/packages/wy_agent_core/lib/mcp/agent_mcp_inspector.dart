import 'package:material_ui/material_ui.dart';

import '../agent_model.dart';
import 'agent_mcp_config.dart';

class AgentMcpTool {
  const AgentMcpTool({
    required this.name,
    this.description = '',
    this.inputSchema = const {},
    this.readOnly = false,
    this.destructive = false,
  });

  final String name;
  final String description;
  final Map<String, dynamic> inputSchema;
  final bool readOnly;
  final bool destructive;
}

class AgentMcpServer {
  const AgentMcpServer({
    required this.id,
    required this.title,
    required this.endpoint,
    this.tools = const [],
  });

  final String id;
  final String title;
  final String endpoint;
  final List<AgentMcpTool> tools;
}

typedef AgentMcpConfigChanged = void Function(
  int sourceIndex,
  Map<String, dynamic> config,
);
