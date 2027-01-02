import 'wayang_api_exception.dart';

/// Resolves a registry message key using the application's active locale.
///
/// The API layer intentionally does not depend on a localization package or
/// generated localization class. The Studio shell supplies this callback from
/// its localization system when one is introduced.
typedef WemMessageResolver = String? Function(String messageKey);

/// Safe, UI-neutral view model for presenting a [WayangApiException].
///
/// A caller can use [message] in a snackbar, [fieldErrors] beside form fields,
/// and [details] / [traceReference] in a dialog or diagnostic surface. This
/// class does not create widgets or decide whether a dialog is appropriate.
class WemErrorPresentation {
  const WemErrorPresentation({
    required this.title,
    required this.message,
    required this.severity,
    required this.retryable,
    required this.fieldErrors,
    required this.details,
    required this.hint,
    required this.traceReference,
    required this.correlationId,
  });

  final String title;
  final String message;
  final String? severity;
  final bool? retryable;
  final List<WemPresentedFieldError> fieldErrors;
  final List<String> details;
  final String? hint;
  final String? traceReference;
  final String? correlationId;

  /// A concise message suitable for existing operation-error surfaces.
  String get displayMessage => [
    message,
    ...details,
    ?hint,
    if (traceReference != null) 'Reference: $traceReference',
  ].join('\n');

  /// Finds the first field message whose name exactly matches an accepted
  /// form-field alias. Nested fields are never matched by their final segment.
  /// A leading JSON Pointer slash is ignored; comparison is case-insensitive.
  String? messageForField(Iterable<String> acceptedNames) {
    final accepted = acceptedNames
        .map(
          (name) => name.trim().replaceFirst(RegExp(r'^/+'), '').toLowerCase(),
        )
        .where((name) => name.isNotEmpty)
        .toSet();
    for (final error in fieldErrors) {
      final name = error.field
          .trim()
          .replaceFirst(RegExp(r'^/+'), '')
          .toLowerCase();
      if (accepted.contains(name)) return error.message;
    }
    return null;
  }

  /// Returns translated messages for server fields not claimed by a form.
  ///
  /// Forms should keep these visible at form level even when another field
  /// error was successfully attached to an input.
  List<String> unmatchedFieldMessages(Iterable<String> acceptedNames) {
    final accepted = acceptedNames
        .map(
          (name) => name.trim().replaceFirst(RegExp(r'^/+'), '').toLowerCase(),
        )
        .where((name) => name.isNotEmpty)
        .toSet();
    return [
      for (final error in fieldErrors)
        if (!accepted.contains(
          error.field.trim().replaceFirst(RegExp(r'^/+'), '').toLowerCase(),
        ))
          error.message,
    ];
  }

  /// Resolves WEM keys first, then preserves the legacy server message.
  ///
  /// A missing/empty translation never exposes the key itself. Field errors
  /// without a translation use a generic safe sentence rather than rendering
  /// an untranslated key or arbitrary server text.
  factory WemErrorPresentation.fromException(
    WayangApiException error, {
    WemMessageResolver? resolveMessage,
    String fallbackTitle = 'Request failed',
    String fallbackFieldMessage = 'This field is invalid.',
  }) {
    final wem = error.wemError;
    final translated = _resolve(resolveMessage, wem?.messageKey);
    final legacyMessage = error.message.trim();
    final message =
        translated ??
        (legacyMessage.isNotEmpty ? legacyMessage : fallbackTitle);

    final fields = <WemPresentedFieldError>[
      for (final field in error.fieldErrors)
        WemPresentedFieldError(
          field: field.field,
          code: field.code,
          message:
              _resolve(resolveMessage, field.messageKey) ??
              fallbackFieldMessage,
        ),
    ];

    final trace = wem?.traceId;
    final correlation = wem?.correlationId;
    return WemErrorPresentation(
      title: fallbackTitle,
      message: message,
      severity: wem?.severity,
      retryable: wem?.retryable,
      fieldErrors: List.unmodifiable(fields),
      details: List.unmodifiable(error.details),
      hint: error.hint,
      traceReference: trace ?? correlation,
      correlationId: correlation,
    );
  }

  static String? _resolve(WemMessageResolver? resolver, String? messageKey) {
    if (resolver == null || messageKey == null || messageKey.isEmpty) {
      return null;
    }
    final value = resolver(messageKey);
    if (value == null || value.trim().isEmpty) return null;
    return value;
  }
}

class WemPresentedFieldError {
  const WemPresentedFieldError({
    required this.field,
    required this.message,
    this.code,
  });

  final String field;
  final String message;
  final String? code;
}
