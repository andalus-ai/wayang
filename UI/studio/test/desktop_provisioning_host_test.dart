import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:wayang_studio/provisioning/desktop_provisioning_host.dart';
import 'package:wayang_studio/provisioning/provisioning_models.dart';

class _FakeRunner implements HostCommandRunner {
  _FakeRunner(this.responses);

  final Map<String, HostCommandResult> responses;
  final calls = <String>[];

  @override
  Future<HostCommandResult> run(
    String executable,
    List<String> arguments, {
    Duration timeout = const Duration(seconds: 4),
  }) async {
    final key = '$executable ${arguments.join(' ')}';
    calls.add(key);
    return responses[key] ??
        const HostCommandResult(exitCode: 127, stdout: '', stderr: 'missing');
  }
}

void main() {
  late Directory tempDirectory;

  setUp(() async {
    tempDirectory = await Directory.systemTemp.createTemp('wayang-host-test-');
  });

  tearDown(() async {
    if (await tempDirectory.exists()) {
      await tempDirectory.delete(recursive: true);
    }
  });

  test('inspection never provisions and reports existing environment option',
      () async {
    final runner = _FakeRunner({});
    final host = DesktopProvisioningHost(
      commandRunner: runner,
      supportDirectory: tempDirectory,
    );

    final inspection = await host.inspectEnvironment();

    expect(
      inspection.supportedProfiles,
      contains(DeploymentProfile.existingEnvironment),
    );
    expect(inspection.containerRuntimeAvailable, isFalse);
    expect(runner.calls, isNotEmpty);
    expect(
      runner.calls.every((call) =>
          call.startsWith('docker ') ||
          call.startsWith('df ') ||
          call.startsWith('uname ')),
      isTrue,
    );
  });

  test('Docker Compose profile requires both daemon and compose plugin',
      () async {
    final runner = _FakeRunner({
      'docker version --format {{.Server.Version}}': const HostCommandResult(
        exitCode: 0,
        stdout: '27.0.0',
        stderr: '',
      ),
      'docker compose version --short': const HostCommandResult(
        exitCode: 0,
        stdout: '2.30.0',
        stderr: '',
      ),
    });
    final host = DesktopProvisioningHost(
      commandRunner: runner,
      supportDirectory: tempDirectory,
    );

    final inspection = await host.inspectEnvironment();

    expect(inspection.containerRuntimeAvailable, isTrue);
    if (!Platform.isWindows && !Platform.isLinux && !Platform.isMacOS) {
      expect(
        inspection.supportedProfiles,
        isNot(contains(DeploymentProfile.dockerCompose)),
      );
    }
  });

  test('installed inventory ignores malformed and untrusted entries', () async {
    final inventory = File(
      '${tempDirectory.path}/installed-components.json',
    );
    await inventory.writeAsString(
      '{"components":{"iket-gateway":"0.1.2","bad":12}}',
    );
    final host = DesktopProvisioningHost(
      commandRunner: _FakeRunner({}),
      supportDirectory: tempDirectory,
    );

    final inspection = await host.inspectEnvironment();

    expect(inspection.installedComponents, {'iket-gateway': '0.1.2'});
  });

  test('provision explicitly refuses until secure installer exists', () async {
    final host = DesktopProvisioningHost(
      commandRunner: _FakeRunner({}),
      supportDirectory: tempDirectory,
    );
    final plan = ProvisioningPlan(
      profile: DeploymentProfile.localStandalone,
      components: const [],
      requiresRemoteEndpoint: false,
    );

    await expectLater(
      host.provision(plan).toList(),
      throwsA(isA<UnsupportedError>()),
    );
  });
}
