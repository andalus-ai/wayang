import 'package:wy_core/utils/utils.dart';

import 'definition_kind.dart';

class DefinitionSummary {
  const DefinitionSummary({
    required this.kind,
    required this.id,
    required this.name,
    required this.hasDraft,
    required this.latestVersion,
    this.updatedAt,
    this.updatedBy,
    this.projectId,
  });

  final DefinitionKind kind;
  final String id;
  final String name;
  final bool hasDraft;

  /// 0 when never published.
  final int latestVersion;
  final DateTime? updatedAt;
  final String? updatedBy;
  final String? projectId;

  bool get isPublished => latestVersion > 0;

  factory DefinitionSummary.fromJson(
          DefinitionKind kind, Map<String, dynamic> j) =>
      DefinitionSummary(
        kind: kind,
        id: j['id'] as String,
        name: (j['name'] as String?) ?? (j['id'] as String),
        hasDraft: j['hasDraft'] == true,
        latestVersion: (j['latestVersion'] as num?)?.toInt() ?? 0,
        updatedAt: parseTime(j['updatedAt']),
        updatedBy: j['updatedBy'] as String?,
        projectId: j['projectId'] as String?,
      );
}
