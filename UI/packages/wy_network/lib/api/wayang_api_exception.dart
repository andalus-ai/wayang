import 'wem_api_error.dart';

/// A non-2xx answer, in the server's error envelope `{code, message, details}`.
class WayangApiException implements Exception {
  /// Creates an exception using the legacy status/code/message/details shape.
  ///
  /// Keep this positional constructor for existing callers that provide
  /// [details] as the fourth argument.
  const WayangApiException(
    this.status,
    this.code,
    this.message, [
    this.details = const [],
  ]) : wemError = null;

  /// Creates an exception that also carries structured WEM metadata.
  const WayangApiException.withWemError(
    this.status,
    this.code,
    this.message, {
    this.details = const [],
    required this.wemError,
  });

  final int status;
  final String code;
  final String message;
  final List<String> details;

  /// Present when the server supplied a structured WEM envelope.
  final WemApiError? wemError;

  String? get category => wemError?.category;
  String? get severity => wemError?.severity;
  bool? get retryable => wemError?.retryable;
  String? get traceId => wemError?.traceId;
  String? get correlationId => wemError?.correlationId;
  List<WemApiFieldError> get fieldErrors => wemError?.fieldErrors ?? const [];

  bool get isConflict => status == 409;
  bool get isNotFound => status == 404;
  bool get isUnauthorized => status == 401;
  bool get isForbidden => status == 403;
  bool get isValidation => status == 422;

  /// Message plus the server's detail lines, for showing in a dialog.
  String get fullMessage =>
      details.isEmpty ? message : '$message\n${details.join('\n')}';

  /// What the person can do about it, for the failures that are about the connection rather than the request (null otherwise).
  String? get hint {
    if (isUnauthorized) {
      return 'Open Settings and enter the API key or token for this server, then retry.';
    }
    if (isForbidden) {
      return 'This account is not allowed to do that. Ask an administrator for the needed role.';
    }
    if (code == 'UNREACHABLE') {
      return 'Check that the server is running and that the server address in Settings is right.';
    }
    if (code == 'TIMEOUT') {
      return 'The server is busy or the address in Settings is wrong. Retry in a moment.';
    }
    return null;
  }

  @override
  String toString() => message;
}
