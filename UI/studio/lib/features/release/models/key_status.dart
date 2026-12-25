/// How far a master-key rotation has got, from `GET /api/v1/secrets/keys`. No secret data.
class KeyStatus {
  const KeyStatus(
      {required this.activeKeyId,
      required this.secretsByKey,
      required this.needRotation});

  final String activeKeyId;
  final Map<String, int> secretsByKey;
  final int needRotation;

  factory KeyStatus.fromJson(Map<String, dynamic> j) {
    final by = <String, int>{};
    final raw = j['secretsByKey'];
    if (raw is Map) {
      raw.forEach((k, v) {
        if (v is num) by['$k'] = v.toInt();
      });
    }
    final n = j['needRotation'];
    return KeyStatus(
        activeKeyId: '${j['activeKeyId'] ?? ''}',
        secretsByKey: by,
        needRotation: n is num ? n.toInt() : 0);
  }

  int get total => secretsByKey.values.fold(0, (a, b) => a + b);

  /// One line for the secrets screen.
  String get summary {
    if (total == 0) {
      return 'Active key ${activeKeyId.isEmpty ? '?' : activeKeyId}; no secrets stored yet.';
    }
    final base = 'Active key $activeKeyId; $total secret(s)';
    return needRotation == 0
        ? '$base, all sealed under it.'
        : '$base, $needRotation still under an older key (use Rotate keys).';
  }
}
