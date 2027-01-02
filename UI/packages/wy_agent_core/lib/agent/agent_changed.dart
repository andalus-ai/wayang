typedef AgentChanged = void Function({
  required String name,
  required String role,
  required String tone,
  required String language,
  required List<String> boundaries,
  required String systemPrompt,
  required String inputTemplate,
});
