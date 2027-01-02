import 'dart:typed_data';

/// Binary response plus normalized headers returned by an authenticated API request.
class ApiBinaryResponse {
  const ApiBinaryResponse({required this.bytes, required this.headers});

  final Uint8List bytes;
  final Map<String, String> headers;

  String? header(String name) => headers[name.toLowerCase()];
}
