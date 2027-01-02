/// Safe, display-only projection of a saved agent offered for delegation.
class AgentSavedAgent {
  const AgentSavedAgent({
    required this.id,
    required this.name,
    this.projectId,
    this.projectName,
  });

  final String id;
  final String name;
  final String? projectId;
  final String? projectName;

  String get label => projectName == null || projectName!.isEmpty
      ? name
      : '$name · $projectName';
}
