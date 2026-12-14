/// Updates only the existing legacy model identifier.
///
/// This intentionally does not infer a provider or create a composite
/// selection object. Non-string legacy values are left untouched.
bool updateBlueprintLegacyModel(
  Map<String, dynamic> document,
  String value,
) {
  final current = document['model'];
  if (current != null && current is! String) return false;

  final normalized = value.trim();
  if (normalized.isEmpty) {
    document.remove('model');
  } else {
    document['model'] = normalized;
  }
  return true;
}
