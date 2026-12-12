/// Applies the Visual Blueprint's identity and behavior fields to the canonical agent document.
///
/// Only the fields owned by this inspector are changed. Unknown document,
/// options, and persona keys remain intact.
bool updateBlueprintAgentBehavior(
  Map<String, dynamic> document, {
  required String name,
  required String role,
  required String tone,
  required String language,
  required List<String> boundaries,
  required String systemPrompt,
  required String inputTemplate,
}) {
  _writeBlueprintAgentText(document, 'name', name);

  final rawOptions = document['options'];
  final options = rawOptions is Map
      ? Map<String, dynamic>.from(rawOptions)
      : <String, dynamic>{};
  final rawPersona = options['persona'];
  final persona = rawPersona is Map
      ? Map<String, dynamic>.from(rawPersona)
      : <String, dynamic>{};

  _writeBlueprintAgentText(persona, 'role', role);
  _writeBlueprintAgentText(persona, 'tone', tone);
  _writeBlueprintAgentText(persona, 'language', language);
  final normalizedBoundaries = boundaries
      .map((value) => value.trim())
      .where((value) => value.isNotEmpty)
      .toList();
  if (normalizedBoundaries.isEmpty) {
    persona.remove('boundaries');
  } else {
    persona['boundaries'] = normalizedBoundaries;
  }

  if (persona.isEmpty) {
    options.remove('persona');
  } else {
    options['persona'] = persona;
  }
  if (options.isEmpty) {
    document.remove('options');
  } else {
    document['options'] = options;
  }

  _writeBlueprintAgentText(document, 'systemPrompt', systemPrompt);
  _writeBlueprintAgentText(document, 'inputTemplate', inputTemplate);
  return true;
}

void _writeBlueprintAgentText(
  Map<String, dynamic> target,
  String key,
  String value,
) {
  final normalized = value.trim();
  if (normalized.isEmpty) {
    target.remove(key);
  } else {
    target[key] = normalized;
  }
}
