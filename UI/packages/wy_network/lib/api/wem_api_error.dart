import 'wem_error_definition.dart';

/// Typed metadata carried by the additive WEM response envelope.
///
/// The HTTP response status remains authoritative for this request. Registry
/// defaults are descriptive metadata and must not drive client retry policy.
class WemApiError {
  const WemApiError({
    required this.code,
    this.category,
    this.severity,
    this.retryable,
    this.messageKey,
    this.traceId,
    this.correlationId,
    this.timestamp,
    this.fieldErrors = const [],
    this.definition,
  });

  final String code;
  final String? category;
  final String? severity;
  final bool? retryable;
  final String? messageKey;
  final String? traceId;
  final String? correlationId;
  final DateTime? timestamp;
  final List<WemApiFieldError> fieldErrors;
  final WemErrorDefinition? definition;

  factory WemApiError.fromMap(Map<dynamic, dynamic> json) {
    final rawCode = json['code'];
    final code = rawCode is String && rawCode.trim().isNotEmpty
        ? rawCode.trim()
        : 'UNKNOWN';
    final rawFields = json['fieldErrors'];
    final fields = <WemApiFieldError>[];
    if (rawFields is List) {
      for (final item in rawFields.take(50)) {
        if (item is! Map) continue;
        final field = item['field'];
        final messageKey = item['messageKey'];
        final fieldCode = item['code'];
        if (field is! String || field.isEmpty || field.length > 160) continue;
        if (messageKey is! String ||
            messageKey.isEmpty ||
            messageKey.length > 160)
          continue;
        fields.add(
          WemApiFieldError(
            field: field,
            messageKey: messageKey,
            code: fieldCode is String && fieldCode.length <= 32
                ? fieldCode
                : null,
          ),
        );
      }
    }

    final rawTimestamp = json['timestamp'];
    DateTime? timestamp;
    if (rawTimestamp is String) {
      timestamp = DateTime.tryParse(rawTimestamp);
    }

    final definition = WemErrorCatalog.find(code);
    return WemApiError(
      code: code,
      category: _string(json['category']) ?? definition?.category,
      severity: _string(json['severity']) ?? definition?.severity,
      retryable: json['retryable'] is bool
          ? json['retryable'] as bool
          : definition?.retryable,
      messageKey: _string(json['messageKey']) ?? definition?.messageKey,
      traceId: _boundedString(json['traceId'], 128),
      correlationId: _boundedString(json['correlationId'], 128),
      timestamp: timestamp,
      fieldErrors: List.unmodifiable(fields),
      definition: definition,
    );
  }

  static String? _string(Object? value) =>
      value is String && value.isNotEmpty ? value : null;

  static String? _boundedString(Object? value, int maxLength) =>
      value is String && value.isNotEmpty && value.length <= maxLength
      ? value
      : null;
}

class WemApiFieldError {
  const WemApiFieldError({
    required this.field,
    required this.messageKey,
    this.code,
  });

  final String field;
  final String messageKey;
  final String? code;
}
