import 'agent_tool_form.dart';

/// A tool another agent or skill already defines, offered for reuse.
class ReusableTool {
  const ReusableTool(this.source, this.tool);
  final String source;
  final AgentToolForm tool;
}
