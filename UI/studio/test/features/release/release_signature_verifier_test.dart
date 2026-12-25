import 'dart:convert';
import 'dart:typed_data';

import 'package:crypto/crypto.dart';
import 'package:cryptography/cryptography.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wayang_studio/features/release/services/release_signature_verifier.dart';

const _spkiPrefix = <int>[
  0x30, 0x2a, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x03, 0x21, 0x00
];

Future<({ReleaseSignatureVerifier verifier, String signature, String keyId, String publicKeyDerBase64})>
    _signedArchive(Uint8List bytes) async {
  final algorithm = Ed25519();
  final seed = List<int>.generate(32, (index) => index + 1);
  final keyPair = await algorithm.newKeyPair();
  final publicKey = await keyPair.extractPublicKey();
  final der = <int>[..._spkiPrefix, ...publicKey.bytes];
  final keyId = sha256.convert(der).toString().substring(0, 16);
  final statement =
      utf8.encode('wayang-release-v1:${sha256.convert(bytes)}');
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
