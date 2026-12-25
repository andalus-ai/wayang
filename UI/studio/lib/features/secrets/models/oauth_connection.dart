import 'package:wy_core/utils/utils.dart';

/// A connected account (OAuth). Holds no tokens.
class OAuthConnectionInfo {
  const OAuthConnectionInfo({
    required this.id,
    required this.provider,
    required this.clientId,
    required this.scopes,
    required this.status,
    required this.secretRef,
    this.connectedAt,
  });
  final String id;
  final String provider;
  final String clientId;
  final List<String> scopes;
  final String status; // PENDING | CONNECTED | REVOKED
  final String
      secretRef; // what to put in a node/trigger config, e.g. ${secret:oauth.work}
  final DateTime? connectedAt;

  factory OAuthConnectionInfo.fromJson(Map<String, dynamic> j) =>
      OAuthConnectionInfo(
        id: j['id'] as String,
        provider: (j['provider'] as String?) ?? '',
        clientId: (j['clientId'] as String?) ?? '',
        scopes: [
          for (final x in (j['scopes'] as List? ?? const [])) x.toString()
        ],
        status: (j['status'] as String?) ?? 'PENDING',
        secretRef: (j['secretRef'] as String?) ?? '',
        connectedAt: parseTime(j['connectedAt']),
      );
}
