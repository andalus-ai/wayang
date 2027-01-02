import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'provisioning_host.dart';
import 'provisioning_models.dart';

/// Injectable command boundary keeps host inspection deterministic in tests.
abstract interface class HostCommandRunner {
  Future<HostCommandResult> run(
    String executable,
    List<String> arguments, {
    Duration timeout = const Duration(seconds: 4),
  });
}

class HostCommandResult {
  const HostCommandResult({
    required this.exitCode,
    required this.stdout,
    required this.stderr,
  });

  final int exitCode;
  final String stdout;
  final String stderr;

  bool get succeeded => exitCode == 0;
}

class IoHostCommandRunner implements HostCommandRunner {
  const IoHostCommandRunner();

  @override
  Future<HostCommandResult> run(
    String executable,
    List<String> arguments, {
    Duration timeout = const Duration(seconds: 4),
  }) async {
    try {
      final result = await Process.run(
        executable,
        arguments,
        runInShell: false,
      ).timeout(timeout);
      return HostCommandResult(
        exitCode: result.exitCode,
        stdout: result.stdout.toString(),
        stderr: result.stderr.toString(),
      );
    } on ProcessException catch (error) {
      return HostCommandResult(
        exitCode: -1,
        stdout: '',
        stderr: error.message,
      );
    } on TimeoutException {
      return const HostCommandResult(
        exitCode: -2,
        stdout: '',
        stderr: 'Command timed out.',
      );
    }
  }
}

/// Read-only desktop host inspection. It does not install, start, stop or
/// modify services. All process invocations use argument arrays, never a shell.
class DesktopProvisioningHost implements ProvisioningHost {
  DesktopProvisioningHost({
    HostCommandRunner commandRunner = const IoHostCommandRunner(),
    Directory? supportDirectory,
  })  : _commandRunner = commandRunner,
        _supportDirectory = supportDirectory ?? _defaultSupportDirectory();

  final HostCommandRunner _commandRunner;
  final Directory _supportDirectory;

  static Directory _defaultSupportDirectory() {
    final home = Platform.environment['HOME'] ??
        Platform.environment['USERPROFILE'] ??
        Directory.current.path;
    switch (Platform.operatingSystem) {
      case 'macos':
        return Directory('$home/Library/Application Support/Wayang');
      case 'windows':
        final appData = Platform.environment['APPDATA'];
        return Directory(
          appData == null ? '$home/AppData/Roaming/Wayang' : '$appData/Wayang',
        );
      default:
        final xdg = Platform.environment['XDG_DATA_HOME'];
        return Directory(
          xdg == null ? '$home/.local/share/wayang' : '$xdg/wayang',
        );
    }
  }

  @override
  Future<ProvisioningInspection> inspectEnvironment() async {
    final isDesktop = const {'macos', 'linux', 'windows'}
        .contains(Platform.operatingSystem);
    final supported = <DeploymentProfile>{
      DeploymentProfile.existingEnvironment,
    };
    if (isDesktop) supported.add(DeploymentProfile.localStandalone);

    final dockerServer = await _commandRunner.run(
      'docker',
      const ['version', '--format', '{{.Server.Version}}'],
    );
    final dockerCompose = dockerServer.succeeded
        ? await _commandRunner.run(
            'docker',
            const ['compose', 'version', '--short'],
          )
        : const HostCommandResult(exitCode: -1, stdout: '', stderr: '');
    final dockerAvailable =
        dockerServer.succeeded && dockerCompose.succeeded;
    if (isDesktop && dockerAvailable) {
      supported.add(DeploymentProfile.dockerCompose);
    }

    final diskBytes = await _availableDiskBytes();
    final installed = await _readInstalledInventory();

    return ProvisioningInspection(
      supportedProfiles: Set.unmodifiable(supported),
      installedComponents: Map.unmodifiable(installed),
      availableDiskBytes: diskBytes ?? 0,
      containerRuntimeAvailable: dockerAvailable,
      platformId: '${Platform.operatingSystem}-${await _architecture()}',
    );
  }

  Future<String> _architecture() async {
    final environment = Platform.environment;
    final windowsArchitecture = environment['PROCESSOR_ARCHITEW6432'] ??
        environment['PROCESSOR_ARCHITECTURE'];
    if (Platform.isWindows) return windowsArchitecture ?? 'unknown';
    final result = await _commandRunner.run('uname', const ['-m']);
    return result.succeeded && result.stdout.trim().isNotEmpty
        ? result.stdout.trim()
        : 'unknown';
  }

  Future<int?> _availableDiskBytes() async {
    if (Platform.isMacOS || Platform.isLinux) {
      final result = await _commandRunner.run(
        'df',
        ['-Pk', _supportDirectory.parent.path],
      );
      if (!result.succeeded) return null;
      final lines = result.stdout.trim().split('\n');
      if (lines.length < 2) return null;
      final columns = lines.last.trim().split(RegExp(r'\s+'));
      if (columns.length < 4) return null;
      final availableKiB = int.tryParse(columns[3]);
      return availableKiB == null ? null : availableKiB * 1024;
    }

    if (Platform.isWindows) {
      final drive = _supportDirectory.path.substring(0, 2);
      final result = await _commandRunner.run(
        'powershell',
        [
          '-NoProfile',
          '-NonInteractive',
          '-Command',
          r'(Get-PSDrive -PSProvider FileSystem | Where-Object { $_.Name -eq $args[0].Substring(0,1) }).Free',
          drive,
        ],
      );
      if (!result.succeeded) return null;
      return int.tryParse(result.stdout.trim());
    }
    return null;
  }

  Future<Map<String, String>> _readInstalledInventory() async {
    final inventoryFile =
        File('${_supportDirectory.path}/installed-components.json');
    if (!await inventoryFile.exists()) return const {};
    try {
      final decoded = jsonDecode(await inventoryFile.readAsString());
      if (decoded is! Map<String, dynamic>) return const {};
      final components = decoded['components'];
      if (components is! Map) return const {};
      final inventory = <String, String>{};
      for (final entry in components.entries) {
        if (entry.key is String && entry.value is String) {
          inventory[entry.key as String] = entry.value as String;
        }
      }
      return inventory;
    } on FormatException {
      // A corrupt inventory must not be trusted as proof that a binary exists.
      return const {};
    } on FileSystemException {
      return const {};
    }
  }

  @override
  Future<ProvisioningPlan> validatePlan(ProvisioningPlan plan) async {
    final inspection = await inspectEnvironment();
    if (!inspection.supportedProfiles.contains(plan.profile)) {
      throw StateError(
        'Deployment profile "${plan.profile.name}" is not supported on this host.',
      );
    }
    if (plan.profile == DeploymentProfile.dockerCompose &&
        !inspection.containerRuntimeAvailable) {
      throw StateError(
        'Docker Engine and the Docker Compose plugin must both be available.',
      );
    }
    return plan;
  }

  @override
  Stream<ProvisioningProgress> provision(ProvisioningPlan plan) async* {
    throw UnsupportedError(
      'Installation is not enabled: trusted release manifests, artifact '
      'verification and owned-process supervision are not implemented yet.',
    );
  }

  @override
  Future<List<ComponentHealth>> getHealth() async => const [];

  @override
  Future<void> stopOwnedServices() async {
    // Inspection-only implementation has no owned child processes to stop.
  }
}
