import '../agent/agent_tool_form.dart';

/// A ready-made tool the author can add with one click and then adjust.
class ToolSuggestion {
  const ToolSuggestion(this.label, this.tool);
  final String label;
  final AgentToolForm tool;
}
