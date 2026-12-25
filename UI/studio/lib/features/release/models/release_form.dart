import '../services/release_helper.dart';

/// What a release is called and what it is (the second phase of a project: from designed to runnable without this server).
/// The server validates every field again; this only catches typos before the round trip.
class ReleaseForm {
  const ReleaseForm({
    this.target = 'SERVICE',
    this.groupId = 'com.example',
    this.artifactId = '',
    this.version = '1.0.0',
    this.packageName = '',
    this.port = 8080,
    this.profile = 'full',
  });

  final String target; // SERVICE | STANDALONE | GAMELAN
  final String groupId;
  final String artifactId; // empty: the server derives it from the project name
  final String version;
  final String packageName; // empty: derived
  final int port;
  final String profile; // full | automation | integration | agentic

  static const profiles = ['full', 'automation', 'integration', 'agentic'];
  static const targets = ['SERVICE', 'STANDALONE', 'GAMELAN'];

  ReleaseForm copyWith(
          {String? target,
          String? groupId,
          String? artifactId,
          String? version,
          String? packageName,
          int? port,
          String? profile}) =>
      ReleaseForm(
        target: target ?? this.target,
        groupId: groupId ?? this.groupId,
        artifactId: artifactId ?? this.artifactId,
        version: version ?? this.version,
        packageName: packageName ?? this.packageName,
        port: port ?? this.port,
        profile: profile ?? this.profile,
      );

  Map<String, dynamic> toJson() => {
        'target': target,
        'groupId': groupId,
        'version': version,
        'port': port,
        'profile': profile,
        if (artifactId.isNotEmpty) 'artifactId': artifactId,
        if (packageName.isNotEmpty) 'package': packageName,
      };

  /// First problem with the form, or null.
  String? get problem =>
      releaseFieldProblem('groupId', groupId) ??
      (artifactId.isEmpty
          ? null
          : releaseFieldProblem('artifactId', artifactId)) ??
      releaseFieldProblem('version', version) ??
      (packageName.isEmpty
          ? null
          : releaseFieldProblem('package', packageName)) ??
      (port < 1 || port > 65535 ? 'port must be 1..65535' : null);
}
