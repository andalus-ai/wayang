/// A saved agent that a process can use, with the project it lives in.
class AgentChoice {
  const AgentChoice(
      {required this.id, required this.name, this.projectId, this.projectName});
  final String id;
  final String name;
  final String? projectId;
  final String? projectName;

  /// "Name · Project", or just the name for an agent outside any project.
  String get label => projectName == null ? name : '$name · $projectName';
}
