import 'dart:convert';

import '../models/release_form.dart';

const _javaKeywords = {
  'abstract', 'assert', 'boolean', 'break', 'byte', 'case', 'catch', 'char',
  'class', 'const', 'continue', 'default', 'do', 'double', 'else', 'enum',
  'extends', 'final', 'finally', 'float', 'for', 'goto', 'if', 'implements',
  'import', 'instanceof', 'int', 'interface', 'long', 'native', 'new',
  'package', 'private', 'protected', 'public', 'return', 'short', 'static',
  'strictfp', 'super', 'switch', 'synchronized', 'this', 'throw', 'throws',
  'transient', 'try', 'void', 'volatile', 'while', 'true', 'false', 'null', '_',
};

/// Mirrors the server's configuration key/value checks. The API remains authoritative.
String? configProblem(String key, String value) {
  if (!RegExp(r'^[A-Za-z0-9_.-]{1,100}$').hasMatch(key)) {
    return 'Setting names must be 1 to 100 letters, digits, dots, underscores, or hyphens.';
  }
  if (RegExp(r'(token|secret|password|passwd|apikey|api_key|private|credential)',
          caseSensitive: false)
      .hasMatch(key)) {
    return 'This setting name looks like a credential; store it as a secret instead.';
  }
  if (value.length > 4096) return 'Setting values must be at most 4096 characters.';
  if (value.contains(r'$' + '{')) {
    return "Setting values may not contain '\${'; references are not expanded inside values.";
  }
  for (final codeUnit in value.codeUnits) {
    if (codeUnit < 0x20 && codeUnit != 0x0a && codeUnit != 0x09) {
      return 'Setting values may not contain control characters.';
    }
  }
  return null;
}

/// Validates Maven coordinates and Java package names before a release request.
String? releaseFieldProblem(String field, String value) {
  final v = value.trim();
  final dotted = RegExp(r'^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)*$');
  switch (field) {
    case 'groupId':
      return v.length <= 100 && dotted.hasMatch(v)
          ? null
          : 'groupId: lower-case dotted name such as com.example';
    case 'package':
      if (v.length > 100 || !dotted.hasMatch(v)) {
        return 'package: lower-case dotted name such as com.example.release';
      }
      for (final part in v.split('.')) {
        if (_javaKeywords.contains(part)) {
          return "package: '$part' is a Java keyword";
        }
      }
      return null;
    case 'artifactId':
      return RegExp(r'^[a-z0-9][a-z0-9._-]{0,99}$').hasMatch(v)
          ? null
          : "artifactId: lower-case letters, digits, '.', '_' or '-'";
    case 'version':
      return RegExp(r'^[A-Za-z0-9][A-Za-z0-9._-]{0,49}$').hasMatch(v)
          ? null
          : "version: letters, digits, '.', '_' or '-'";
  }
  return null;
}

/// The command that downloads a release. The token is supplied by the operator's shell.
String releaseDownloadCommand(
    String baseUrl, String projectId, ReleaseForm form, String zipName) {
  final base = baseUrl.endsWith('/')
      ? baseUrl.substring(0, baseUrl.length - 1)
      : baseUrl;
  final body = jsonEncode(form.toJson());
  final escapedBody = body.replaceAll("'", "'\\''");
  return "curl -sS -X POST '$base/api/v1/projects/$projectId/release' -H \"Authorization: Bearer \\$WAYANG_TOKEN\" "
      "-H 'Content-Type: application/json' -d '" + escapedBody + "' -o '" + zipName + "'";
}

/// Parameters of the assistant templates, checked before sending (the server checks again).
String? assistantFieldProblem(String field, String value) {
  final v = value.trim();
  switch (field) {
    case 'chatId':
      return RegExp(r'^-?[0-9]{1,18}$').hasMatch(v)
          ? null
          : 'Your Telegram chat id: a number';
    case 'channelId':
      return RegExp(r'^[CDG][A-Z0-9]{2,20}$').hasMatch(v)
          ? null
          : 'A Slack channel id such as D0123ABCD';
    case 'model':
      return RegExp(r'^[a-z0-9]{2,20}/[A-Za-z0-9._:-]{1,80}$').hasMatch(v)
          ? null
          : 'provider/model, for example openai/gpt-4o-mini';
    case 'lookupUrl':
      return v.isEmpty ||
              (RegExp(r"^https://[A-Za-z0-9.-]+(:[0-9]{1,5})?(/[A-Za-z0-9._~%!$&'()*+,;=:/-]*)?$")
                      .hasMatch(v) &&
                  v.length <= 300)
          ? null
          : 'An https address without credentials, spaces or a query string';
    case 'lookupSecret':
      return v.isEmpty || RegExp(r'^[A-Za-z][A-Za-z0-9_]{0,63}$').hasMatch(v)
          ? null
          : 'A secret name: letters, digits, underscore';
    case 'lookupDescription':
      return v.length <= 200 ? null : 'At most 200 characters';
    case 'calendarConnection':
      return RegExp(r'^[A-Za-z0-9_-]{1,40}$').hasMatch(v)
          ? null
          : 'Letters, digits, - and _';
    case 'topic':
      return v.isNotEmpty && v.length <= 300
          ? null
          : 'What the brief covers, up to 300 characters';
    case 'cron':
      return RegExp(
              r'^(@(hourly|daily|midnight|weekly|monthly|yearly|annually)|\S+( \S+){4})$',
              caseSensitive: false)
          .hasMatch(v)
          ? null
          : 'Five fields, for example 0 8 * * 1-5';
    case 'timezone':
      return RegExp(r'^[A-Za-z][A-Za-z0-9_+/-]{0,60}$').hasMatch(v)
          ? null
          : 'A time zone such as Asia/Jakarta or UTC';
    case 'memoryTurns':
      final n = int.tryParse(v);
      return n != null && n >= 0 && n <= 30
          ? null
          : 'A whole number from 0 to 30 (0 = no memory)';
    case 'imageModel':
      return RegExp(r'^[A-Za-z0-9._:/-]{1,100}$').hasMatch(v)
          ? null
          : 'A model name: letters, digits and . _ : / -';
    case 'emailRecipients':
      if (v.isEmpty) return null;
      final parts = v.split(',').map((a) => a.trim()).toList();
      if (parts.length > 10) return 'At most 10 addresses';
      return parts.every((a) =>
              RegExp(r'^[^\s@,]{1,64}@[^\s@,]{1,200}\.[^\s@,]{2,}$')
                  .hasMatch(a))
          ? null
          : 'Comma-separated email addresses';
    case 'persona':
      return v.length <= 1000 ? null : 'At most 1000 characters';
    case 'name':
      return v.isNotEmpty && v.length <= 80 ? null : '1 to 80 characters';
  }
  return null;
}
 + '{')) {
    return "Setting values may not contain '\${'; references are not expanded inside values.";
  }
  for (final codeUnit in value.codeUnits) {
    if (codeUnit < 0x20 && codeUnit != 0x0a && codeUnit != 0x09) {
      return 'Setting values may not contain control characters.';
    }
  }
  return null;
}

/// Validates Maven coordinates and Java package names before a release request.
String? releaseFieldProblem(String field, String value) {
  final v = value.trim();
  final dotted = RegExp(r'^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)*$');
  switch (field) {
    case 'groupId':
      return v.length <= 100 && dotted.hasMatch(v)
          ? null
          : 'groupId: lower-case dotted name such as com.example';
    case 'package':
      if (v.length > 100 || !dotted.hasMatch(v)) {
        return 'package: lower-case dotted name such as com.example.release';
      }
      for (final part in v.split('.')) {
        if (_javaKeywords.contains(part)) {
          return "package: '$part' is a Java keyword";
        }
      }
      return null;
    case 'artifactId':
      return RegExp(r'^[a-z0-9][a-z0-9._-]{0,99}$').hasMatch(v)
          ? null
          : "artifactId: lower-case letters, digits, '.', '_' or '-'";
    case 'version':
      return RegExp(r'^[A-Za-z0-9][A-Za-z0-9._-]{0,49}$').hasMatch(v)
          ? null
          : "version: letters, digits, '.', '_' or '-'";
  }
  return null;
}

/// The command that downloads a release. The token is supplied by the operator's shell.
String releaseDownloadCommand(
    String baseUrl, String projectId, ReleaseForm form, String zipName) {
  final base = baseUrl.endsWith('/')
      ? baseUrl.substring(0, baseUrl.length - 1)
      : baseUrl;
  final body = jsonEncode(form.toJson());
  return "curl -sS -X POST '$base/api/v1/projects/$projectId/release' -H \"Authorization: Bearer \$WAYANG_TOKEN\" "
      "-H 'Content-Type: application/json' -d '\${body.replaceAll("'", "'\\''")}' -o '$zipName'";
}

/// Parameters of the assistant templates, checked before sending (the server checks again).
String? assistantFieldProblem(String field, String value) {
  final v = value.trim();
  switch (field) {
    case 'chatId':
      return RegExp(r'^-?[0-9]{1,18}$').hasMatch(v)
          ? null
          : 'Your Telegram chat id: a number';
    case 'channelId':
      return RegExp(r'^[CDG][A-Z0-9]{2,20}$').hasMatch(v)
          ? null
          : 'A Slack channel id such as D0123ABCD';
    case 'model':
      return RegExp(r'^[a-z0-9]{2,20}/[A-Za-z0-9._:-]{1,80}$').hasMatch(v)
          ? null
          : 'provider/model, for example openai/gpt-4o-mini';
    case 'lookupUrl':
      return v.isEmpty ||
              (RegExp(r"^https://[A-Za-z0-9.-]+(:[0-9]{1,5})?(/[A-Za-z0-9._~%!$&'()*+,;=:/-]*)?$")
                      .hasMatch(v) &&
                  v.length <= 300)
          ? null
          : 'An https address without credentials, spaces or a query string';
    case 'lookupSecret':
      return v.isEmpty || RegExp(r'^[A-Za-z][A-Za-z0-9_]{0,63}$').hasMatch(v)
          ? null
          : 'A secret name: letters, digits, underscore';
    case 'lookupDescription':
      return v.length <= 200 ? null : 'At most 200 characters';
    case 'calendarConnection':
      return RegExp(r'^[A-Za-z0-9_-]{1,40}$').hasMatch(v)
          ? null
          : 'Letters, digits, - and _';
    case 'topic':
      return v.isNotEmpty && v.length <= 300
          ? null
          : 'What the brief covers, up to 300 characters';
    case 'cron':
      return RegExp(
              r'^(@(hourly|daily|midnight|weekly|monthly|yearly|annually)|\S+( \S+){4})$',
              caseSensitive: false)
          .hasMatch(v)
          ? null
          : 'Five fields, for example 0 8 * * 1-5';
    case 'timezone':
      return RegExp(r'^[A-Za-z][A-Za-z0-9_+/-]{0,60}$').hasMatch(v)
          ? null
          : 'A time zone such as Asia/Jakarta or UTC';
    case 'memoryTurns':
      final n = int.tryParse(v);
      return n != null && n >= 0 && n <= 30
          ? null
          : 'A whole number from 0 to 30 (0 = no memory)';
    case 'imageModel':
      return RegExp(r'^[A-Za-z0-9._:/-]{1,100}$').hasMatch(v)
          ? null
          : 'A model name: letters, digits and . _ : / -';
    case 'emailRecipients':
      if (v.isEmpty) return null;
      final parts = v.split(',').map((a) => a.trim()).toList();
      if (parts.length > 10) return 'At most 10 addresses';
      return parts.every((a) =>
              RegExp(r'^[^\s@,]{1,64}@[^\s@,]{1,200}\.[^\s@,]{2,}$')
                  .hasMatch(a))
          ? null
          : 'Comma-separated email addresses';
    case 'persona':
      return v.length <= 1000 ? null : 'At most 1000 characters';
    case 'name':
      return v.isNotEmpty && v.length <= 80 ? null : '1 to 80 characters';
  }
  return null;
}
