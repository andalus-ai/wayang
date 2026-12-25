/// Updates the canonical options.guardrails object without replacing options.
///
/// The fields and bounds match Wayang's AgentGuardrails runtime contract.
/// Unknown document/options/guardrail keys are retained; malformed containers
/// are rejected instead of being silently replaced.
bool updateBlueprintGuardrails(
  Map<String, dynamic> document, {
  required String maxOutputChars,
  required List<String> redact,
  required String blockedTerms,
}) {
  final rawOptions = document['options'];
  if (rawOptions != null && rawOptions is! Map) return false;
  final options = rawOptions is Map
      ? Map<String, dynamic>.from(rawOptions)
      : <String, dynamic>{};
  final rawGuardrails = options['guardrails'];
  if (rawGuardrails != null && rawGuardrails is! Map) return false;
  final guardrails = rawGuardrails is Map
      ? Map<String, dynamic>.from(rawGuardrails)
      : <String, dynamic>{};

  final maxText = maxOutputChars.trim();
  int? max;
  if (maxText.isNotEmpty) {
    max = int.tryParse(maxText);
    if (max == null || max < 1 || max > 100000) return false;
  }

  const allowedRedactions = {'email', 'phone', 'card'};
  final normalizedRedact = <String>{};
  for (final value in redact) {
    if (!allowedRedactions.contains(value)) return false;
    normalizedRedact.add(value);
  }

  final terms = <String>[];
  for (final raw in blockedTerms.split('\n')) {
    final term = raw.trim();
    if (term.isEmpty) continue;
    if (term.length > 100) return false;
    terms.add(term);
  }
  if (terms.length > 50) return false;

  if (max == null) {
    guardrails.remove('maxOutputChars');
  } else {
    guardrails['maxOutputChars'] = max;
  }
  if (normalizedRedact.isEmpty) {
    guardrails.remove('redact');
  } else {
    guardrails['redact'] = normalizedRedact.toList()..sort();
  }
  if (terms.isEmpty) {
    guardrails.remove('blockedTerms');
  } else {
    guardrails['blockedTerms'] = terms;
  }

  if (guardrails.isEmpty) {
    options.remove('guardrails');
  } else {
    options['guardrails'] = guardrails;
  }
  if (options.isNotEmpty || rawOptions is Map) {
    document['options'] = options;
  } else {
    document.remove('options');
  }
  return true;
}
