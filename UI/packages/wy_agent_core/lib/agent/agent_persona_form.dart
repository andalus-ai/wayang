class AgentPersonaForm {
  const AgentPersonaForm({
    this.role = '',
    this.tone = '',
    this.language = '',
    this.boundaries = const [],
  });
  final String role;
  final String tone;
  final String language;
  final List<String> boundaries;

  bool get isEmpty =>
      role.trim().isEmpty &&
      tone.trim().isEmpty &&
      language.trim().isEmpty &&
      boundaries.every((b) => b.trim().isEmpty);

  static AgentPersonaForm read(Map<String, dynamic> doc) {
    final opts = doc['options'];
    final p = opts is Map ? opts['persona'] : null;
    if (p is! Map) return const AgentPersonaForm();
    final b = p['boundaries'];
    return AgentPersonaForm(
      role: p['role'] is String ? p['role'] as String : '',
      tone: p['tone'] is String ? p['tone'] as String : '',
      language: p['language'] is String ? p['language'] as String : '',
      boundaries: b is List
          ? [for (final x in b) x is String ? x : '']
          : const [],
    );
  }

  /// The same block the server puts before the system prompt (AgentPersona.compose), over the raw (not yet templated) prompt.
  String compose(String systemPrompt) {
    final sb = StringBuffer();
    if (role.trim().isNotEmpty) sb.write('Role: ${role.trim()}\n');
    if (tone.trim().isNotEmpty) sb.write('Tone: ${tone.trim()}\n');
    if (language.trim().isNotEmpty) sb.write('Reply in: ${language.trim()}\n');
    final lines = [
      for (final b in boundaries)
        if (b.trim().isNotEmpty) b.trim(),
    ];
    if (lines.isNotEmpty) {
      sb.write('Boundaries (never do these):\n');
      for (final l in lines) {
        sb.write('- $l\n');
      }
    }
    if (systemPrompt.trim().isNotEmpty) sb.write('\n$systemPrompt');
    return sb.toString().trimRight();
  }
}
