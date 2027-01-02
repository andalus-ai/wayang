import 'dart:convert';
import 'dart:typed_data';

import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:crypto/crypto.dart';
import 'package:cryptography/cryptography.dart';
import 'package:wy_network/api/api_client.dart';
import 'package:wy_release/release/screens/release_screen.dart';
import 'package:wy_release/release/services/release_signature_verifier.dart';
import 'package:wayang_studio/features/projects/provider/project_provider.dart';
import 'package:wy_studio_core/studio/wayang_repository.dart';
import 'package:wy_studio_core/providers/repository_provider.dart';
import 'package:wy_schema/wy_schema.dart';

http.Response jsonResponse(int status, Object body) => http.Response(
      jsonEncode(body),
      status,
      headers: {'content-type': 'application/json'},
    );

Widget releaseApp(WayangRepository repository,
        {ReleaseArchiveSaver? saveArchive,
        ReleaseSignatureVerifier? signatureVerifier}) =>
    ProviderScope(
      overrides: [
        projectsProvider.overrideWith(
          (ref) async => const [Project(id: 'project-1', name: 'Demo project')],
        ),
        repositoryProvider.overrideWith((ref) => repository),
      ],
      child: MaterialApp(
        home: Scaffold(
            body: ReleaseScreen(
                saveArchive: saveArchive,
                signatureVerifier: signatureVerifier)),
      ),
    );

const _releaseSpkiPrefix = <int>[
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

Future<({Map<String, String> headers, ReleaseSignatureVerifier verifier})>
    signedArchiveHeaders(Uint8List bytes) async {
  final algorithm = Ed25519();
  final keyPair = await algorithm.newKeyPair();
  final publicKey = await keyPair.extractPublicKey();
  final der = <int>[..._releaseSpkiPrefix, ...publicKey.bytes];
  final keyId = sha256.convert(der).toString().substring(0, 16);
  final digest = sha256.convert(bytes).toString();
  final signature = await algorithm.sign(
    utf8.encode('wayang-release-v1:$digest'),
    keyPair: keyPair,
  );
  return (
    headers: {
      'content-type': 'application/zip',
      'x-wayang-release-sha256': digest,
      'x-wayang-release-signature-ed25519': base64.encode(signature.bytes),
      'x-wayang-release-key-id': keyId,
    },
    verifier: ReleaseSignatureVerifier(
      trustedPublicKeys: {keyId: base64.encode(der)},
    ),
  );
}

Map<String, Object?> successfulReleasePlan() => {
      'target': 'SERVICE',
      'artifactId': 'demo-project',
      'version': '1.0.0',
      'processes': <String>[],
      'components': <String>[],
      'connectors': <String>[],
      'usesAgents': false,
      'requiredSecrets': <String>[],
      'requiredConfig': <String>[],
      'files': <String>[],
      'notes': <String>[],
      'bundleSha256': '',
      'dependencyGraph': <String, Object>{},
    };

void main() {
  testWidgets('mounted release screen maps preview WEM failures to the panel',
      (tester) async {
    final client = MockClient((request) async {
      expect(request.method, 'POST');
      expect(request.url.path, '/api/v1/projects/project-1/release/plan');
      return jsonResponse(422, {
        'code': 'WYG-PUBL-001',
        'message': 'Preview validation failed.',
        'category': 'VALIDATION',
        'severity': 'ERROR',
        'retryable': false,
        'traceId': 'trace-screen-preview',
        'fieldErrors': [
          {
            'field': 'definitions[0].version',
            'messageKey': 'release.definition.notPublished',
          }
        ],
      });
    });
    final repository = WayangRepository(
      ApiClient(const ApiConfig(baseUrl: 'http://localhost:8080'),
          client: client),
    );

    await tester.pumpWidget(releaseApp(repository));
    await tester.pumpAndSettle();
    await tester.ensureVisible(find.text('Preview release'));
    await tester.tap(find.text('Preview release'));
    await tester.pumpAndSettle();

    expect(find.text('Release preview failed'), findsOneWidget);
    expect(
      find.byWidgetPredicate((widget) =>
          widget is SelectableText &&
          widget.data ==
              'Preview validation failed.\nReference: trace-screen-preview'),
      findsOneWidget,
    );
    expect(
      find.text(
        'definitions[0].version: This field is invalid.',
      ),
      findsOneWidget,
    );
  });

  testWidgets('archive-generation failure is separate from preview failure',
      (tester) async {
    var previewRequested = false;
    Map<String, dynamic>? previewRequestBody;
    final client = MockClient((request) async {
      if (request.url.path.endsWith('/release/plan')) {
        previewRequested = true;
        previewRequestBody = jsonDecode(request.body) as Map<String, dynamic>;
        return jsonResponse(200, {
          'target': 'SERVICE',
          'artifactId': 'demo-project',
          'version': '1.0.0',
          'processes': <String>[],
          'components': <String>[],
          'connectors': <String>[],
          'usesAgents': false,
          'requiredSecrets': <String>[],
          'requiredConfig': <String>[],
          'files': <String>[],
          'notes': <String>[],
          'bundleSha256': '',
          'dependencyGraph': <String, Object>{},
        });
      }
      expect(previewRequested, isTrue);
      expect(jsonDecode(request.body), previewRequestBody);
      expect(request.url.path, '/api/v1/projects/project-1/release');
      return jsonResponse(503, {
        'code': 'WYG-PUBL-002',
        'message': 'Archive generation is temporarily unavailable.',
        'category': 'INFRASTRUCTURE',
        'severity': 'ERROR',
        'retryable': true,
        'traceId': 'trace-archive',
      });
    });
    final repository = WayangRepository(
      ApiClient(const ApiConfig(baseUrl: 'http://localhost:8080'),
          client: client),
    );

    await tester.pumpWidget(releaseApp(repository));
    await tester.pumpAndSettle();
    await tester.ensureVisible(find.text('Preview release'));
    await tester.tap(find.text('Preview release'));
    await tester.pumpAndSettle();
    expect(find.text('Release plan is ready'), findsOneWidget);

    await tester.ensureVisible(find.text('Download release ZIP'));
    await tester.tap(find.text('Download release ZIP'));
    await tester.pumpAndSettle();

    expect(find.text('Release preview failed'), findsNothing);
    expect(
        find.textContaining('Archive generation is temporarily unavailable.'),
        findsOneWidget);
  });
  testWidgets('empty project list explains how to begin release preparation',
      (tester) async {
    final repository = WayangRepository(
      ApiClient(const ApiConfig(baseUrl: 'http://localhost:8080'),
          client: MockClient((_) async => jsonResponse(200, []))),
    );
    await tester.pumpWidget(ProviderScope(
      overrides: [
        projectsProvider.overrideWith((ref) async => const <Project>[]),
        repositoryProvider.overrideWith((ref) => repository),
      ],
      child: const MaterialApp(home: Scaffold(body: ReleaseScreen())),
    ));
    await tester.pumpAndSettle();

    expect(find.text('Create a project before preparing a release'),
        findsOneWidget);
    expect(find.text('Preview release'), findsNothing);
  });

  testWidgets('cancelled archive save is not reported as a successful download',
      (tester) async {
    var saveDialogOpened = false;
    final client = MockClient((request) async {
      if (request.url.path.endsWith('/release/plan')) {
        return jsonResponse(200, {
          'target': 'SERVICE',
          'artifactId': 'demo-project',
          'version': '1.0.0',
          'processes': <String>[],
          'components': <String>[],
          'connectors': <String>[],
          'usesAgents': false,
          'requiredSecrets': <String>[],
          'requiredConfig': <String>[],
          'files': <String>[],
          'notes': <String>[],
          'bundleSha256': '',
          'dependencyGraph': <String, Object>{},
        });
      }
      expect(request.url.path, '/api/v1/projects/project-1/release');
      return http.Response.bytes([1, 2, 3], 200,
          headers: {
            'content-type': 'application/zip',
            'x-wayang-release-sha256':
                '039058c6f2c0cb492c533b0a4d14ef77cc0f78abccced5287d84a1a2011cfb81',
          });
    });
    final repository = WayangRepository(
      ApiClient(const ApiConfig(baseUrl: 'http://localhost:8080'),
          client: client),
    );

    await tester.pumpWidget(releaseApp(repository, saveArchive: (name, bytes) {
      saveDialogOpened = true;
      expect(name, 'demo-project-1.0.0.zip');
      expect(bytes, [1, 2, 3]);
      return Future<String?>.value(null);
    }));
    await tester.pumpAndSettle();
    await tester.ensureVisible(find.text('Preview release'));
    await tester.tap(find.text('Preview release'));
    await tester.pumpAndSettle();
    await tester.ensureVisible(find.text('Download release ZIP'));
    await tester.tap(find.text('Download release ZIP'));
    await tester.pumpAndSettle();

    expect(saveDialogOpened, isTrue);
    expect(find.textContaining('Release archive saved:'), findsNothing);
    expect(
        find.textContaining('could not be generated or saved'), findsNothing);
  });

  testWidgets('archive digest mismatch blocks saving the generated file',
      (tester) async {
    var saveAttempted = false;
    final client = MockClient((request) async {
      if (request.url.path.endsWith('/release/plan')) {
        return jsonResponse(200, {
          'target': 'SERVICE',
          'artifactId': 'demo-project',
          'version': '1.0.0',
          'processes': <String>[],
          'components': <String>[],
          'connectors': <String>[],
          'usesAgents': false,
          'requiredSecrets': <String>[],
          'requiredConfig': <String>[],
          'files': <String>[],
          'notes': <String>[],
          'bundleSha256': '',
          'dependencyGraph': <String, Object>{},
        });
      }
      expect(request.url.path, '/api/v1/projects/project-1/release');
      return http.Response.bytes([1, 2, 3], 200,
          headers: {
            'content-type': 'application/zip',
            'x-wayang-release-sha256': List.filled(64, '0').join(),
          });
    });
    final repository = WayangRepository(
      ApiClient(const ApiConfig(baseUrl: 'http://localhost:8080'),
          client: client),
    );

    await tester.pumpWidget(releaseApp(repository, saveArchive: (_, __) {
      saveAttempted = true;
      return Future<String?>.value('/tmp/should-not-exist.zip');
    }));
    await tester.pumpAndSettle();
    await tester.ensureVisible(find.text('Preview release'));
    await tester.tap(find.text('Preview release'));
    await tester.pumpAndSettle();
    await tester.ensureVisible(find.text('Download release ZIP'));
    await tester.tap(find.text('Download release ZIP'));
    await tester.pumpAndSettle();

    expect(saveAttempted, isFalse);
    expect(
      find.textContaining('failed its SHA-256 integrity check'),
      findsOneWidget,
    );
    expect(find.textContaining('Release archive saved:'), findsNothing);
  });

  testWidgets('valid trusted Ed25519 signature is verified before saving',
      (tester) async {
    final bytes = Uint8List.fromList([1, 2, 3]);
    final signed = await signedArchiveHeaders(bytes);
    var saveAttempted = false;
    final client = MockClient((request) async {
      if (request.url.path.endsWith('/release/plan')) {
        return jsonResponse(200, successfulReleasePlan());
      }
      return http.Response.bytes(bytes, 200, headers: signed.headers);
    });
    final repository = WayangRepository(
      ApiClient(const ApiConfig(baseUrl: 'http://localhost:8080'),
          client: client),
    );

    await tester.pumpWidget(releaseApp(
      repository,
      signatureVerifier: signed.verifier,
      saveArchive: (name, archive) async {
        saveAttempted = true;
        expect(archive, bytes);
        return '/tmp/$name';
      },
    ));
    await tester.pumpAndSettle();
    await tester.ensureVisible(find.text('Preview release'));
    await tester.tap(find.text('Preview release'));
    await tester.pumpAndSettle();
    await tester.ensureVisible(find.text('Download release ZIP'));
    await tester.tap(find.text('Download release ZIP'));
    await tester.pumpAndSettle();

    expect(saveAttempted, isTrue);
    expect(find.textContaining('Publisher signature verified with trusted key'),
        findsOneWidget);
  });

  testWidgets('unknown publisher key blocks archive saving', (tester) async {
    final bytes = Uint8List.fromList([1, 2, 3]);
    final signed = await signedArchiveHeaders(bytes);
    var saveAttempted = false;
    final client = MockClient((request) async {
      if (request.url.path.endsWith('/release/plan')) {
        return jsonResponse(200, successfulReleasePlan());
      }
      return http.Response.bytes(bytes, 200, headers: signed.headers);
    });
    final repository = WayangRepository(
      ApiClient(const ApiConfig(baseUrl: 'http://localhost:8080'),
          client: client),
    );

    await tester.pumpWidget(releaseApp(
      repository,
      signatureVerifier: ReleaseSignatureVerifier(trustedPublicKeys: const {}),
      saveArchive: (name, archive) async {
        saveAttempted = true;
        return '/tmp/$name';
      },
    ));
    await tester.pumpAndSettle();
    await tester.ensureVisible(find.text('Preview release'));
    await tester.tap(find.text('Preview release'));
    await tester.pumpAndSettle();
    await tester.ensureVisible(find.text('Download release ZIP'));
    await tester.tap(find.text('Download release ZIP'));
    await tester.pumpAndSettle();

    expect(saveAttempted, isFalse);
    expect(find.textContaining('untrusted publisher key'), findsOneWidget);
    expect(find.textContaining('Release archive saved:'), findsNothing);
  });




  testWidgets('required signature policy blocks a correctly checksummed unsigned archive',
      (tester) async {
    final bytes = Uint8List.fromList([1, 2, 3]);
    var saveAttempted = false;
    final client = MockClient((request) async {
      if (request.url.path.endsWith('/release/plan')) {
        return jsonResponse(200, successfulReleasePlan());
      }
      return http.Response.bytes(bytes, 200, headers: {
        'content-type': 'application/zip',
        'x-wayang-release-sha256': sha256.convert(bytes).toString(),
      });
    });
    final repository = WayangRepository(
      ApiClient(const ApiConfig(baseUrl: 'http://localhost:8080'),
          client: client),
    );

    await tester.pumpWidget(releaseApp(
      repository,
      signatureVerifier: ReleaseSignatureVerifier(
        trustedPublicKeys: const {},
        requireSignature: true,
      ),
      saveArchive: (_, __) async {
        saveAttempted = true;
        return '/tmp/should-not-be-saved.zip';
      },
    ));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Preview release'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Download release ZIP'));
    await tester.pumpAndSettle();

    expect(saveAttempted, isFalse);
    expect(
      find.textContaining('signature verification is required'),
      findsOneWidget,
    );
  });

  testWidgets('invalid trusted publisher signature blocks archive saving',
      (tester) async {
    final bytes = Uint8List.fromList([1, 2, 3]);
    final signed = await signedArchiveHeaders(bytes);
    final tamperedHeaders = {
      ...signed.headers,
      'x-wayang-release-signature-ed25519':
          base64.encode(List<int>.filled(64, 0)),
    };
    var saveAttempted = false;
    final client = MockClient((request) async {
      if (request.url.path.endsWith('/release/plan')) {
        return jsonResponse(200, successfulReleasePlan());
      }
      return http.Response.bytes(bytes, 200, headers: tamperedHeaders);
    });
    final repository = WayangRepository(
      ApiClient(const ApiConfig(baseUrl: 'http://localhost:8080'),
          client: client),
    );

    await tester.pumpWidget(releaseApp(
      repository,
      signatureVerifier: signed.verifier,
      saveArchive: (_, __) async {
        saveAttempted = true;
        return '/tmp/should-not-be-saved.zip';
      },
    ));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Preview release'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Download release ZIP'));
    await tester.pumpAndSettle();

    expect(saveAttempted, isFalse);
    expect(find.textContaining('release signature is invalid'), findsOneWidget);
  });

}
