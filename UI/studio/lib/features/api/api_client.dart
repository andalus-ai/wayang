import 'dart:async';
import 'dart:convert';
import 'dart:typed_data';

import 'package:http/http.dart' as http;

import 'wem_api_error.dart';

/// Where the Wayang API lives and how to authenticate. The tenant is **not** configured here: the server takes it
/// from the verified token, never from the client.
class ApiConfig {
  const ApiConfig({required this.baseUrl, this.token, this.tenant});

  final String baseUrl;
  final String? token;

  /// Sent as `X-Tenant` (Numu mode): the tenant to act in. The server checks membership; it is a request, not a claim.
  final String? tenant;

  bool get isConfigured => baseUrl.trim().isNotEmpty;

  ApiConfig copyWith({String? baseUrl, String? token, bool clearToken = false, String? tenant}) => ApiConfig(
        baseUrl: baseUrl ?? this.baseUrl,
        token: clearToken ? null : (token ?? this.token),
        tenant: tenant ?? this.tenant,
      );
}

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
  String get fullMessage => details.isEmpty ? message : '$message\n${details.join('\n')}';

  /// What the person can do about it, for the failures that are about the connection rather than the request (null otherwise).
  String? get hint {
    if (isUnauthorized) return 'Open Settings and enter the API key or token for this server, then retry.';
    if (isForbidden) return 'This account is not allowed to do that. Ask an administrator for the needed role.';
    if (code == 'UNREACHABLE') return 'Check that the server is running and that the server address in Settings is right.';
    if (code == 'TIMEOUT') return 'The server is busy or the address in Settings is wrong. Retry in a moment.';
    return null;
  }

  @override
  String toString() => message;
}

/// Binary response plus normalized headers returned by an authenticated API request.
class ApiBinaryResponse {
  const ApiBinaryResponse({required this.bytes, required this.headers});

  final Uint8List bytes;
  final Map<String, String> headers;

  String? header(String name) => headers[name.toLowerCase()];
}

/// Thin JSON-over-HTTP wrapper: auth header, timeouts, and turning errors into [WayangApiException].
class ApiClient {
  ApiClient(this.config, {http.Client? client, this.timeout = const Duration(seconds: 30)}) : _http = client ?? http.Client();

  final ApiConfig config;
  final Duration timeout;
  final http.Client _http;

  Uri _uri(String path, Map<String, String?>? query) {
    final base = config.baseUrl.trim().replaceAll(RegExp(r'/+$'), '');
    final params = <String, String>{
      if (query != null)
        for (final e in query.entries)
          if (e.value != null && e.value!.isNotEmpty) e.key: e.value!,
    };
    return Uri.parse('$base$path').replace(queryParameters: params.isEmpty ? null : params);
  }

  Map<String, String> _headers({String? contentType, String? accept, Map<String, String>? extra}) => {
        'Accept': accept ?? 'application/json',
        if (contentType != null) 'Content-Type': contentType,
        if (config.token != null && config.token!.isNotEmpty) 'Authorization': 'Bearer ${config.token}',
        if (config.tenant != null && config.tenant!.isNotEmpty) 'X-Tenant': config.tenant!,
        ...?extra,
      };

  /// GET returning decoded JSON (null for an empty body).
  Future<dynamic> getJson(String path, {Map<String, String?>? query}) async {
    final r = await _run(() => _http.get(_uri(path, query), headers: _headers()));
    return _decode(r);
  }

  /// GET returning the raw text (used for the BPMN XML export).
  Future<String> getText(String path, {Map<String, String?>? query, String accept = 'application/xml'}) async {
    final r = await _run(() => _http.get(_uri(path, query), headers: _headers(accept: accept)));
    _throwIfError(r);
    return utf8.decode(r.bodyBytes);
  }

  Future<dynamic> sendJson(String method, String path, {Object? body, Map<String, String>? headers, Map<String, String?>? query}) async {
    final req = http.Request(method, _uri(path, query))
      ..headers.addAll(_headers(contentType: 'application/json', extra: headers));
    if (body != null) req.body = jsonEncode(body);
    final r = await _run(() async => http.Response.fromStream(await _http.send(req)));
    return _decode(r);
  }

  /// POST JSON and retain the binary response and integrity headers (e.g. release ZIPs).
  Future<ApiBinaryResponse> postBytes(String path, {Object? body}) async {
    final response = await _run(() => _http.post(
          _uri(path, null),
          headers: _headers(contentType: 'application/json',
              accept: 'application/zip, application/octet-stream'),
          body: body == null ? null : jsonEncode(body),
        ));
    _throwIfError(response);
    return ApiBinaryResponse(
      bytes: Uint8List.fromList(response.bodyBytes),
      headers: {
        for (final entry in response.headers.entries)
          entry.key.toLowerCase(): entry.value,
      },
    );
  }

  Future<dynamic> postText(String path, String body, {String contentType = 'application/xml'}) async {
    final r = await _run(() => _http.post(_uri(path, null), headers: _headers(contentType: contentType), body: body));
    return _decode(r);
  }

  Future<http.Response> _run(Future<http.Response> Function() call) async {
    try {
      return await call().timeout(timeout);
    } on TimeoutException {
      throw const WayangApiException(0, 'TIMEOUT', 'The server did not answer in time');
    } on http.ClientException catch (e) {
      throw WayangApiException(0, 'UNREACHABLE', 'Cannot reach the server: ${e.message}');
    }
  }

  dynamic _decode(http.Response r) {
    _throwIfError(r);
    if (r.bodyBytes.isEmpty) return null;
    return jsonDecode(utf8.decode(r.bodyBytes));
  }

  void _throwIfError(http.Response r) {
    if (r.statusCode >= 200 && r.statusCode < 300) return;
    String code = 'HTTP_${r.statusCode}';
    String message = 'Request failed (HTTP ${r.statusCode})';
    var details = <String>[];
    WemApiError? wemError;
    try {
      final body = jsonDecode(utf8.decode(r.bodyBytes));
      if (body is Map) {
        final candidate = body['code'];
        if (candidate is String && candidate.isNotEmpty) code = candidate;
        final legacyMessage = body['message'];
        final problemDetail = body['detail'];
        final problemTitle = body['title'];
        if (legacyMessage is String) {
          message = legacyMessage;
        } else if (problemDetail is String) {
          message = problemDetail;
        } else if (problemTitle is String) {
          message = problemTitle;
        }
        if (body['details'] is List) {
          details = [
            for (final value in (body['details'] as List).take(50))
              if (value is String) value,
          ];
        }
        if (code.startsWith('WYG-') ||
            body['category'] is String ||
            body['severity'] is String ||
            body['retryable'] is bool ||
            body['messageKey'] is String ||
            body['fieldErrors'] is List ||
            body['traceId'] is String ||
            body['correlationId'] is String) {
          wemError = WemApiError.fromMap(body);
        }
      }
    } catch (_) {
      // Non-JSON or malformed payload: retain a safe status-based fallback.
    }
    final structuredError = wemError;
    if (structuredError == null) {
      throw WayangApiException(r.statusCode, code, message, details);
    }
    throw WayangApiException.withWemError(
      r.statusCode,
      code,
      message,
      details: details,
      wemError: structuredError,
    );
  }
}

/// What to show a person for any failure.
String errText(Object e) {
  if (e is! WayangApiException) return '$e';
  final h = e.hint;
  return h == null ? e.fullMessage : '${e.fullMessage}\n$h';
}

/// True when the failure is about reaching or signing in to the server, so the person should be offered Settings.
bool needsSettings(Object e) => e is WayangApiException && (e.isUnauthorized || e.code == 'UNREACHABLE' || e.code == 'TIMEOUT');
