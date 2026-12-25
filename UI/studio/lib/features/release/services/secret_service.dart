/// What the server will refuse in a secret name, caught before the round trip. `null` = fine. The server decides.
String? secretNameProblem(String name) {
  if (name.isEmpty) return 'Enter a name';
  if (!RegExp(r'^[A-Za-z0-9_.-]{1,100}$').hasMatch(name)) {
    return 'Use letters, digits, _ . - (up to 100)';
  }
  if (name.startsWith('vault.')) {
    return 'vault.* names are read from Vault, not stored here';
  }
  if (name.startsWith('file.')) {
    return 'file.* names are read from mounted files, not stored here';
  }
  for (final c in const ['aws.', 'gcp.', 'azure.']) {
    if (name.startsWith(c)) {
      return '$c* names are read from the cloud secret service, not stored here';
    }
  }
  if (name.startsWith('oauth.') || name.startsWith('oauth-')) {
    return 'oauth names are reserved';
  }
  return null;
}

/// Names that the server refuses for a setting because they look like credentials: warn before sending.
final _credentialLike = RegExp(
    r'(token|secret|password|passwd|apikey|api_key|private|credential)',
    caseSensitive: false);

/// A message when [key] or [value] would be refused, else null. The server re-checks everything.
String? configProblem(String key, String value) {
  if (!RegExp(r'^[A-Za-z0-9_.-]{1,100}$').hasMatch(key)) {
    return 'Use 1-100 letters, digits, "_", "." or "-".';
  }
  if (_credentialLike.hasMatch(key)) {
    return 'This looks like a credential: store it as a secret and use \${secret:NAME}.';
  }
  if (value.length > 4096) return 'At most 4096 characters.';
  if (value.contains(r'${')) {
    return 'A value may not contain \${...}: references are not expanded inside settings.';
  }
  return null;
}
