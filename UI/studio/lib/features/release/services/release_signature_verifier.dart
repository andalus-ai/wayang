import 'dart:convert';
import 'dart:typed_data';

import 'package:crypto/crypto.dart';
import 'package:cryptography/cryptography.dart';

/// Outcome of checking the Ed25519 signature attached to a release archive.
enum ReleaseSignatureStatus {
  verified,
  unsigned,
  unknownKey,
  invalid,
  malformed,
}

/// A signature result that is safe to present in Studio.
class ReleaseSignatureVerification {
  const ReleaseSignatureVerification(this.status, {this.keyId});

  final ReleaseSignatureStatus status;
  final String? keyId;

  bool get isVerified => status == ReleaseSignatureStatus.verified;
}

/// Verifies release signatures against public keys configured independently
/// from the archive response. The server's response never establishes trust.
class ReleaseSignatureVerifier {
  ReleaseSignatureVerifier({
    required Map<String, String> trustedPublicKeys,
    this.requireSignature = false,
  }) : _trustedKeys = _loadTrustedKeys(trustedPublicKeys);

  /// Build trust from a compile-time JSON map:
  /// WAYANG_RELEASE_TRUSTED_KEYS='{"<key-id>":"<base64 X.509 DER>"}'.
  /// The key material is public, but the build configuration is the trust
  /// anchor and must come from an operator-controlled source.
  factory ReleaseSignatureVerifier.fromEnvironment({
    String? trustedKeysJson,
    bool? requireSignature,
  }) {
    final encoded = trustedKeysJson ??
        const String.fromEnvironment('WAYANG_RELEASE_TRUSTED_KEYS');
    final signatureRequired = requireSignature ??
        const bool.fromEnvironment('WAYANG_REQUIRE_RELEASE_SIGNATURE');

    if (encoded.trim().isEmpty) {
      return ReleaseSignatureVerifier(
        trustedPublicKeys: const {},
        requireSignature: signatureRequired,
      );
    }

    final decoded = jsonDecode(encoded);
    if (decoded is! Map) {
      throw const FormatException(
        'WAYANG_RELEASE_TRUSTED_KEYS must be a JSON object',
      );
    }

    final keys = <String, String>{};
    for (final entry in decoded.entries) {
      if (entry.key is! String || entry.value is! String) {
        throw const FormatException(
          'Release trust entries must map key IDs to base64 X.509 keys',
        );
      }
      keys[entry.key as String] = entry.value as String;
    }

    return ReleaseSignatureVerifier(
      trustedPublicKeys: keys,
      requireSignature: signatureRequired,
    );
  }

  final Map<String, SimplePublicKey> _trustedKeys;
  final bool requireSignature;

  Future<ReleaseSignatureVerification> verify({
    required Uint8List archiveBytes,
    required String? signatureBase64,
    required String? keyId,
  }) async {
    final signature = signatureBase64?.trim();
    final id = keyId?.trim().toLowerCase();

    if ((signature == null || signature.isEmpty) &&
        (id == null || id.isEmpty)) {
      return const ReleaseSignatureVerification(
        ReleaseSignatureStatus.unsigned,
      );
    }

    if (signature == null ||
        signature.isEmpty ||
        id == null ||
        id.isEmpty ||
        !RegExp(r'^[0-9a-f]{16}
      return ReleaseSignatureVerification(
        ReleaseSignatureStatus.malformed,
        keyId: id,
      );
    }

    final trustedKey = _trustedKeys[id];
    if (trustedKey == null) {
      return ReleaseSignatureVerification(
        ReleaseSignatureStatus.unknownKey,
        keyId: id,
      );
    }

    try {
      final signatureBytes = base64.decode(signature);
      if (signatureBytes.length != 64) {
        return ReleaseSignatureVerification(
          ReleaseSignatureStatus.invalid,
          keyId: id,
        );
      }

      final digest = sha256.convert(archiveBytes).toString();
      final statement = utf8.encode('wayang-release-v1:$digest');
      final valid = await Ed25519().verify(
        statement,
        signature: Signature(signatureBytes, publicKey: trustedKey),
      );

      return ReleaseSignatureVerification(
        valid
            ? ReleaseSignatureStatus.verified
            : ReleaseSignatureStatus.invalid,
        keyId: id,
      );
    } on FormatException {
      return ReleaseSignatureVerification(
        ReleaseSignatureStatus.invalid,
        keyId: id,
      );
    } on ArgumentError {
      return ReleaseSignatureVerification(
        ReleaseSignatureStatus.invalid,
        keyId: id,
      );
    }
  }

  static Map<String, SimplePublicKey> _loadTrustedKeys(
    Map<String, String> encodedKeys,
  ) {
    final result = <String, SimplePublicKey>{};
    for (final entry in encodedKeys.entries) {
      final id = entry.key.toLowerCase();
      if (!RegExp(r'^[0-9a-f]{16}$').hasMatch(id)) {
        throw FormatException('Invalid release signing key ID: ${entry.key}');
      }

      final der = base64.decode(entry.value);
      final raw = _ed25519RawKey(der);
      final actualId = sha256.convert(der).toString().substring(0, 16);
      if (actualId != id) {
        throw FormatException(
          'Release signing key ID does not match its X.509 public key: $id',
        );
      }
      result[id] = SimplePublicKey(raw, type: KeyPairType.ed25519);
    }
    return Map.unmodifiable(result);
  }

  /// Strictly accepts the JDK Ed25519 SubjectPublicKeyInfo encoding:
  /// SEQUENCE(algorithm Ed25519, BIT STRING(32-byte public key)).
  static List<int> _ed25519RawKey(List<int> der) {
    const prefix = <int>[
      0x30,
      0x2a,
      0x30,
      0x05,
      0x06,
      0x03,
      0x2b,
      0x65,
      0x70,
      0x03,
      0x21,
      0x00,
    ];

    if (der.length != prefix.length + 32) {
      throw const FormatException(
        'Invalid Ed25519 X.509 public key length',
      );
    }
    for (var i = 0; i < prefix.length; i++) {
      if (der[i] != prefix[i]) {
        throw const FormatException(
          'Unsupported X.509 public key encoding',
        );
      }
    }
    return Uint8List.fromList(der.sublist(prefix.length));
  }
}
).hasMatch(id)) {
      return ReleaseSignatureVerification(
        ReleaseSignatureStatus.malformed,
        keyId: id,
      );
    }

    final trustedKey = _trustedKeys[id];
    if (trustedKey == null) {
      return ReleaseSignatureVerification(
        ReleaseSignatureStatus.unknownKey,
        keyId: id,
      );
    }

    try {
      final signatureBytes = base64.decode(signature);
      if (signatureBytes.length != 64) {
        return ReleaseSignatureVerification(
          ReleaseSignatureStatus.invalid,
          keyId: id,
        );
      }

      final digest = sha256.convert(archiveBytes).toString();
      final statement = utf8.encode('wayang-release-v1:$digest');
      final valid = await Ed25519().verify(
        statement,
        signature: Signature(signatureBytes, publicKey: trustedKey),
      );

      return ReleaseSignatureVerification(
        valid
            ? ReleaseSignatureStatus.verified
            : ReleaseSignatureStatus.invalid,
        keyId: id,
      );
    } on FormatException {
      return ReleaseSignatureVerification(
        ReleaseSignatureStatus.invalid,
        keyId: id,
      );
    } on ArgumentError {
      return ReleaseSignatureVerification(
        ReleaseSignatureStatus.invalid,
        keyId: id,
      );
    }
  }

  static Map<String, SimplePublicKey> _loadTrustedKeys(
    Map<String, String> encodedKeys,
  ) {
    final result = <String, SimplePublicKey>{};
    for (final entry in encodedKeys.entries) {
      final id = entry.key.toLowerCase();
      if (!RegExp(r'^[0-9a-f]{16}$').hasMatch(id)) {
        throw FormatException('Invalid release signing key ID: ${entry.key}');
      }

      final der = base64.decode(entry.value);
      final raw = _ed25519RawKey(der);
      final actualId = sha256.convert(der).toString().substring(0, 16);
      if (actualId != id) {
        throw FormatException(
          'Release signing key ID does not match its X.509 public key: $id',
        );
      }
      result[id] = SimplePublicKey(raw, type: KeyPairType.ed25519);
    }
    return Map.unmodifiable(result);
  }

  /// Strictly accepts the JDK Ed25519 SubjectPublicKeyInfo encoding:
  /// SEQUENCE(algorithm Ed25519, BIT STRING(32-byte public key)).
  static List<int> _ed25519RawKey(List<int> der) {
    const prefix = <int>[
      0x30,
      0x2a,
      0x30,
      0x05,
      0x06,
      0x03,
      0x2b,
      0x65,
      0x70,
      0x03,
      0x21,
      0x00,
    ];

    if (der.length != prefix.length + 32) {
      throw const FormatException(
        'Invalid Ed25519 X.509 public key length',
      );
    }
    for (var i = 0; i < prefix.length; i++) {
      if (der[i] != prefix[i]) {
        throw const FormatException(
          'Unsupported X.509 public key encoding',
        );
      }
    }
    return Uint8List.fromList(der.sublist(prefix.length));
  }
}
