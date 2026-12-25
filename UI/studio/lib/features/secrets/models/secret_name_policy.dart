/// Validates secret names before they are sent to the API.
///
/// Secret values are write-only; this policy only validates the public key name.
String? secretNameProblem(String name) {
  final value = name.trim();
  if (value.isEmpty) return 'Enter a secret name.';
  if (value.length > 100) return 'Secret names must be at most 100 characters.';
  if (!RegExp(r'^[A-Za-z0-9][A-Za-z0-9._-]*$').hasMatch(value)) {
    return 'Use letters, digits, dots, underscores, or hyphens.';
  }
  final lower = value.toLowerCase();
  if (lower.startsWith('vault.')) return 'Names beginning with Vault are reserved.';
  if (lower.startsWith('file.')) return 'Names beginning with file are reserved for files.';
  if (lower.startsWith('oauth-')) return 'Names beginning with oauth- are reserved.';
  if (RegExp(r'^(aws|azure|gcp)\.').hasMatch(lower)) {
    return 'Names beginning with cloud provider prefixes are reserved.';
  }
  return null;
}
