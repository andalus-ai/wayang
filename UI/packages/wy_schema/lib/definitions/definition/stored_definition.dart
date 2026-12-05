import 'package:wy_core/utils/utils.dart';

import 'definition_kind.dart';

/// A stored draft (`version == 0`) or an immutable published version.
class StoredDefinition {
  const StoredDefinition({
    required this.kind,
    required this.id,
    required this.version,
    required this.revision,
    required this.document,
    this.updatedAt,
    this.updatedBy,
  });

  final DefinitionKind kind;
  final String id;
  final int version;
  final int revision;
  final Map<String, dynamic> document;
  final DateTime? updatedAt;
  final String? updatedBy;

  bool get isDraft => version == 0;

  factory StoredDefinition.fromJson(Map<String, dynamic> j) => StoredDefinition(
        kind: DefinitionKind.values.firstWhere(
            (k) => k.path == '${j['kind']}'.toLowerCase(),
            orElse: () => DefinitionKind.process),
        id: j['id'] as String,
        version: (j['version'] as num?)?.toInt() ?? 0,
        revision: (j['revision'] as num?)?.toInt() ?? 0,
        document: asMap(j['document']),
        updatedAt: parseTime(j['updatedAt']),
        updatedBy: j['updatedBy'] as String?,
      );
}
