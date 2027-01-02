import 'dart:convert';
import 'dart:typed_data';

import 'package:crypto/crypto.dart';
import 'package:cryptography/cryptography.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wy_release/release/services/release_signature_verifier.dart';

const _spkiPrefix = <int>[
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
  0x00
];

Future<
    ({
      ReleaseSignatureVerifier verifier,
      String signature,
      String keyId,
      String publicKeyDerBase64
    })> _signedArchive(Uint8List bytes) async {
  final algorithm = Ed25519();
  final keyPair = await algorithm.newKeyPair();
  final publicKey = await keyPair.extractPublicKey();
  final der = <int>[..._spkiPrefix, ...publicKey.bytes];
  final keyId = sha256.convert(der).toString().substring(0, 16);
  final statement = utf8.encode('wayang-release-v1:${sha256.convert(bytes)}');
  final signature = await algorithm.sign(statement, keyPair: keyPair);
  return (
    verifier: ReleaseSignatureVerifier(
      trustedPublicKeys: {keyId: base64.encode(der)},
    ),
    signature: base64.encode(signature.bytes),
    keyId: keyId,
    publicKeyDerBase64: base64.encode(der),
  );
}

void main() {
  test('verifies Ed25519 signature over the publisher release statement',
      () async {
    final bytes = Uint8List.fromList([1, 2, 3, 4]);
    final fixture = await _signedArchive(bytes);

    final result = await fixture.verifier.verify(
      archiveBytes: bytes,
      signatureBase64: fixture.signature,
      keyId: fixture.keyId,
    );

    expect(result.status, ReleaseSignatureStatus.verified);
    expect(result.isVerified, isTrue);
    expect(result.keyId, fixture.keyId);
  });

  test('rejects a signature when the archive bytes change', () async {
    final fixture = await _signedArchive(Uint8List.fromList([1, 2, 3]));

    final result = await fixture.verifier.verify(
      archiveBytes: Uint8List.fromList([1, 2, 4]),
      signatureBase64: fixture.signature,
      keyId: fixture.keyId,
    );

    expect(result.status, ReleaseSignatureStatus.invalid);
  });

  test('does not trust an unknown key ID', () async {
    final fixture = await _signedArchive(Uint8List.fromList([1, 2, 3]));
    final verifier = ReleaseSignatureVerifier(trustedPublicKeys: const {});

    final result = await verifier.verify(
      archiveBytes: Uint8List.fromList([1, 2, 3]),
      signatureBase64: fixture.signature,
      keyId: fixture.keyId,
    );

    expect(result.status, ReleaseSignatureStatus.unknownKey);
    expect(result.isVerified, isFalse);
  });

  test('rejects incomplete signature metadata', () async {
    final fixture = await _signedArchive(Uint8List.fromList([1, 2, 3]));

    final result = await fixture.verifier.verify(
      archiveBytes: Uint8List.fromList([1, 2, 3]),
      signatureBase64: fixture.signature,
      keyId: null,
    );

    expect(result.status, ReleaseSignatureStatus.malformed);
  });

  test('reports unsigned archives separately for explicit policy handling',
      () async {
    final verifier = ReleaseSignatureVerifier(trustedPublicKeys: const {});

    final result = await verifier.verify(
      archiveBytes: Uint8List.fromList([1, 2, 3]),
      signatureBase64: null,
      keyId: null,
    );

    expect(result.status, ReleaseSignatureStatus.unsigned);
  });

  test('rejects malformed signature base64 without throwing', () async {
    final fixture = await _signedArchive(Uint8List.fromList([1, 2, 3]));

    final result = await fixture.verifier.verify(
      archiveBytes: Uint8List.fromList([1, 2, 3]),
      signatureBase64: 'not base64!',
      keyId: fixture.keyId,
    );

    expect(result.status, ReleaseSignatureStatus.invalid);
  });

  test('rejects a decoded signature with the wrong byte length', () async {
    final fixture = await _signedArchive(Uint8List.fromList([1, 2, 3]));

    final result = await fixture.verifier.verify(
      archiveBytes: Uint8List.fromList([1, 2, 3]),
      signatureBase64: base64.encode([1, 2, 3]),
      keyId: fixture.keyId,
    );

    expect(result.status, ReleaseSignatureStatus.invalid);
  });

  test('rejects key-ID-only and signature-only metadata', () async {
    final fixture = await _signedArchive(Uint8List.fromList([1, 2, 3]));

    final missingSignature = await fixture.verifier.verify(
      archiveBytes: Uint8List.fromList([1, 2, 3]),
      signatureBase64: null,
      keyId: fixture.keyId,
    );
    final missingKeyId = await fixture.verifier.verify(
      archiveBytes: Uint8List.fromList([1, 2, 3]),
      signatureBase64: fixture.signature,
      keyId: null,
    );

    expect(missingSignature.status, ReleaseSignatureStatus.malformed);
    expect(missingKeyId.status, ReleaseSignatureStatus.malformed);
  });

  test('rejects malformed configured X.509 public-key encodings', () {
    expect(
      () => ReleaseSignatureVerifier(
        trustedPublicKeys: {'0123456789abcdef': base64.encode(List.filled(44, 0))},
      ),
      throwsFormatException,
    );
  });

  test('loads trusted keys and required-signature policy from environment inputs', () async {
    final fixture = await _signedArchive(Uint8List.fromList([1, 2, 3]));
    final der = fixture.publicKeyDerBase64;

    final verifier = ReleaseSignatureVerifier.fromEnvironment(
      trustedKeysJson: jsonEncode({fixture.keyId: der}),
      requireSignature: true,
    );

    expect(verifier.requireSignature, isTrue);
    final result = await verifier.verify(
      archiveBytes: Uint8List.fromList([1, 2, 3]),
      signatureBase64: fixture.signature,
      keyId: fixture.keyId,
    );
    expect(result.status, ReleaseSignatureStatus.verified);
  });

  test('rejects invalid trust-store JSON shapes', () {
    expect(
      () => ReleaseSignatureVerifier.fromEnvironment(trustedKeysJson: '[]'),
      throwsFormatException,
    );
    expect(
      () => ReleaseSignatureVerifier.fromEnvironment(
        trustedKeysJson: '{"0123456789abcdef": 42}',
      ),
      throwsFormatException,
    );
  });

  test('rejects a configured key whose ID does not match its encoding',
      () async {
    final fixture = await _signedArchive(Uint8List.fromList([1, 2, 3]));
    expect(
      () => ReleaseSignatureVerifier(
        trustedPublicKeys: {
          '0000000000000000': fixture.publicKeyDerBase64,
        },
      ),
      throwsFormatException,
    );
  });
}
