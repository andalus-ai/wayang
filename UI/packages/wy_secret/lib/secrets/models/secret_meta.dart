import 'package:wy_core/utils/utils.dart';

/// Secret metadata only: the server never returns a value.
class SecretMeta {
  const SecretMeta(
      {required this.name,
      required this.version,
      required this.keyId,
      this.updatedAt,
      this.updatedBy});
  final String name;
  final int version;
  final String keyId;
  final DateTime? updatedAt;
  final String? updatedBy;

  factory SecretMeta.fromJson(Map<String, dynamic> j) => SecretMeta(
        name: j['name'] as String,
        version: (j['version'] as num?)?.toInt() ?? 1,
        keyId: (j['keyId'] as String?) ?? '',
        updatedAt: parseTime(j['updatedAt']),
        updatedBy: j['updatedBy'] as String?,
      );
}
