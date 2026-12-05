/// The definition kinds the server stores; [path] is the URL segment.
enum DefinitionKind {
  process('process', 'Processes'),
  decision('decision', 'Decisions'),
  agent('agent', 'Agents'),
  pipeline('pipeline', 'Pipelines'),
  skill('skill', 'Skills');

  const DefinitionKind(this.path, this.label);
  final String path;
  final String label;
}
