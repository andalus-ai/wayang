/// A tool another agent or skill already defines, offered for reuse.
import 'package:wy_agent_plugin/agent/agent_tool_form.dart';

class ReusableTool {
  const ReusableTool(this.source, this.tool);
  final String source;
  final AgentToolForm tool;
}
