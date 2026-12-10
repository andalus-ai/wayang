/// Pure presentation helpers for workspace export/import bundles.
///
/// These functions deliberately accept decoded JSON rather than repository or
/// widget types so the workspace screen and its tests share the same contract.

List<String> parseSelectors(String value) {
  final seen = <String>{};
  for (final token in value.split(RegExp(r'[\\s,]+'))) {
    final selector = token.trim().toLowerCase();
    if (selector.isNotEmpty) seen.add(selector);
  }
  return seen.toList(growable: false);
}

/// Returns false when a server returns definitions outside the requested
/// selection. An absent definitions field is tolerated for older servers.
bool selectionHonoured(
  Map<String, dynamic> bundle,
  List<String> requested,
) {
  if (requested.isEmpty) return true;
  final rawDefinitions = bundle['definitions'];
  if (rawDefinitions is! List) return true;

  final allowed = requested.toSet();
  for (final value in rawDefinitions) {
    if (value is! Map) continue;
    final kind = value['kind'];
    final id = value['id'];
    if (kind is! String || id is! String) continue;
    final selector = '${kind.toLowerCase()}:${id.toLowerCase()}';
    if (!allowed.contains(selector)) return false;
  }
  return true;
}

/// A compact, value-free summary of a workspace bundle.
String bundleDigest(Map<String, dynamic> bundle) {
  final parts = <String>[];
  final project = bundle['project'];
  if (project is Map && project['name'] is String) {
    final name = (project['name'] as String).trim();
    if (name.isNotEmpty) parts.add(name);
  }

  final definitions = bundle['definitions'];
  final definitionList = definitions is List ? definitions : const [];
  final processCount = definitionList.where((item) =>
      item is Map && item['kind']?.toString().toUpperCase() == 'PROCESS').length;
  final decisionCount = definitionList.where((item) =>
      item is Map && item['kind']?.toString().toUpperCase() == 'DECISION').length;
  var definitionSummary = '${definitionList.length} definitions';
  final kinds = <String>[];
  if (processCount > 0) kinds.add('$processCount process');
  if (decisionCount > 0) kinds.add('$decisionCount decision');
  if (kinds.isNotEmpty) definitionSummary += ' (${kinds.join(', ')})';
  parts.add(definitionSummary);

  final triggers = bundle['triggers'];
  final triggerCount = triggers is List ? triggers.length : 0;
  if (triggerCount > 0) parts.add('$triggerCount trigger');

  final requires = bundle['requires'];
  if (requires is Map) {
    final secrets = _stringValues(requires['secrets']);
    final config = _stringValues(requires['config']);
    if (secrets.isNotEmpty) parts.add('needs secrets: ${secrets.join(', ')}');
    if (config.isNotEmpty) parts.add('needs settings: ${config.join(', ')}');
  }

  final integrity = bundle['integrity'];
  final signed = integrity is Map &&
      ((integrity['sha256'] is String && (integrity['sha256'] as String).isNotEmpty) ||
       (integrity['hmac'] is String && (integrity['hmac'] as String).isNotEmpty));
  parts.add(signed ? 'signed' : 'unsigned');
  return parts.join(' · ');
}

List<String> _stringValues(Object? value) {
  if (value is! List) return const [];
  return [
    for (final item in value)
      if (item is String && item.isNotEmpty) item,
  ];
}
