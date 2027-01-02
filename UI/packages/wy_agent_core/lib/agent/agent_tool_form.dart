/// One editable tool. [config] is kept as the parsed JSON object so unknown settings survive.
class AgentToolForm {
  const AgentToolForm({
    this.name = '',
    this.type = '',
    this.description = '',
    this.config = const {},
    this.needsApproval = false,
  });
  final String name;
  final String type;
  final String description;
  final Map<String, dynamic> config;
  final bool needsApproval;
}
