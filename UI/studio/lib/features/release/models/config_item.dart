/// One plain setting. [project] is null for the tenant-wide scope.
class ConfigItem {
  const ConfigItem(
      {required this.key,
      required this.value,
      required this.version,
      this.project,
      this.updatedBy});
  final String key;
  final String value;
  final int version;
  final String? project;
  final String? updatedBy;

  factory ConfigItem.fromJson(Map<String, dynamic> j) => ConfigItem(
        key: '${j['key']}',
        value: '${j['value'] ?? ''}',
        version: (j['version'] as num?)?.toInt() ?? 0,
        project: j['project'] as String?,
        updatedBy: j['updatedBy'] as String?,
      );
}
