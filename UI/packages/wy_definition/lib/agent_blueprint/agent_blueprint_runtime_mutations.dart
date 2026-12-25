/// Updates the canonical optional execution-limit fields.
///
/// Empty input removes the field so the runtime default applies. Invalid or
/// out-of-range input rejects the entire update without partial mutation.
bool updateBlueprintRuntimeLimits(
  Map<String, dynamic> document, {
  required String maxSteps,
  required String timeoutSeconds,
}) {
  final steps = _parseOptionalBoundedInt(maxSteps, min: 1, max: 50);
  final timeout = _parseOptionalBoundedInt(timeoutSeconds, min: 1, max: 3600);
  if (steps == _invalidRuntimeLimit || timeout == _invalidRuntimeLimit) {
    return false;
  }

  _writeOptionalRuntimeLimit(document, 'maxSteps', steps);
  _writeOptionalRuntimeLimit(document, 'timeoutSeconds', timeout);
  return true;
}

const _invalidRuntimeLimit = -1;

int? _parseOptionalBoundedInt(
  String raw, {
  required int min,
  required int max,
}) {
  final value = raw.trim();
  if (value.isEmpty) return null;
  final parsed = int.tryParse(value);
  if (parsed == null || parsed < min || parsed > max) {
    return _invalidRuntimeLimit;
  }
  return parsed;
}

void _writeOptionalRuntimeLimit(
  Map<String, dynamic> document,
  String key,
  int? value,
) {
  if (value == null) {
    document.remove(key);
  } else {
    document[key] = value;
  }
}
