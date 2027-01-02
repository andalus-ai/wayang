class AgentGuardrailsForm {
  const AgentGuardrailsForm({
    this.maxOutputChars,
    this.redact = const [],
    this.blockedTerms = const [],
  });
  final int? maxOutputChars;
  final List<String> redact;
  final List<String> blockedTerms;

  bool get isEmpty =>
      maxOutputChars == null &&
      redact.isEmpty &&
      blockedTerms.every((t) => t.trim().isEmpty);

  static AgentGuardrailsForm read(Map<String, dynamic> doc) {
    final opts = doc['options'];
    final g = opts is Map ? opts['guardrails'] : null;
    if (g is! Map) return const AgentGuardrailsForm();
    final r = g['redact'];
    final t = g['blockedTerms'];
    final max = g['maxOutputChars'];
    return AgentGuardrailsForm(
      maxOutputChars: max is int ? max : null,
      redact: r is List
          ? [
              for (final x in r)
                if (x is String) x,
            ]
          : const [],
      blockedTerms: t is List
          ? [for (final x in t) x is String ? x : '']
          : const [],
    );
  }
}
