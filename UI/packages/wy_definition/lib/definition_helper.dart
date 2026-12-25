import '../../wy_schema/lib/definitions/definition/definition_kind.dart';

/// Definition editor for agents and pipelines. Pipelines expose a visual EIP graph
/// projection alongside JSON editing; both use the same canonical document and API.
/// The starting document for a new definition of [kind].
Map<String, dynamic> newDefinitionTemplate(DefinitionKind kind, String id) => {
  'id': id,
  'name': id,
  if (kind == DefinitionKind.skill) 'instructions': '',
};
