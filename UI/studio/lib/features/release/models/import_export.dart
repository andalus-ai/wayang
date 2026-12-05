class ImportReport {
  const ImportReport({
    required this.dryRun,
    required this.ok,
    required this.items,
    required this.problems,
    required this.warnings,
    required this.missingSecrets,
    required this.secretsChecked,
    required this.missingConfig,
    required this.oauthConnections,
    required this.webhookSecrets,
    this.project,
  });

  final bool dryRun;
  final bool ok;
  final String? project;
  final List<ImportItem> items;
  final List<String> problems;
  final List<String> warnings;
  final List<String> missingSecrets;
  final bool secretsChecked;
  final List<String> missingConfig;
  final List<String> oauthConnections;

  /// Webhook trigger id to its new secret: shown once, never again.
  final Map<String, String> webhookSecrets;

  /// A dry run that found nothing wrong: the only thing "Apply" is offered after.
  bool get canApply => dryRun && ok;

  /// One line counting the items: `3 new · 1 replaced · 4 unchanged · 1 skipped · 1 problem` (parts with a zero count are left out; null
  /// when there are no items). "Unchanged" is what the server found identical; "skipped" is what `onConflict` left alone.
  String? get tally {
    var fresh = 0, replaced = 0, unchanged = 0, skipped = 0, errors = 0;
    for (final i in items) {
      if (i.isError) {
        errors++;
      } else if (i.action == 'unchanged') {
        unchanged++;
      } else if (i.isLeftAlone) {
        skipped++;
      } else if (i.isReplace) {
        replaced++;
      } else {
        fresh++;
      }
    }
    final parts = [
      if (fresh > 0) '$fresh new',
      if (replaced > 0) '$replaced replaced',
      if (unchanged > 0) '$unchanged unchanged',
      if (skipped > 0) '$skipped skipped',
      if (errors > 0) '$errors problem${errors == 1 ? '' : 's'}',
    ];
    return parts.isEmpty ? null : parts.join(' · ');
  }

  /// What the target environment still needs before the imported workflows can run.
  bool get needsSetup =>
      missingSecrets.isNotEmpty ||
      missingConfig.isNotEmpty ||
      oauthConnections.isNotEmpty;

  factory ImportReport.fromJson(Map<String, dynamic> j) {
    List<String> strs(Object? v) =>
        [for (final e in (v as List? ?? const [])) '$e'];
    return ImportReport(
      dryRun: j['dryRun'] == true,
      ok: j['ok'] == true,
      project: j['project'] as String?,
      items: [
        for (final e in (j['items'] as List? ?? const []))
          ImportItem.fromJson(Map<String, dynamic>.from(e as Map))
      ],
      problems: strs(j['problems']),
      warnings: strs(j['warnings']),
      missingSecrets: strs(j['missingSecrets']),
      secretsChecked: j['secretsChecked'] == true,
      missingConfig: strs(j['missingConfig']),
      oauthConnections: strs(j['oauthConnections']),
      webhookSecrets: {
        for (final e in (j['webhookSecrets'] as Map? ?? const {}).entries)
          '${e.key}': '${e.value}'
      },
    );
  }
}

class ImportItem {
  const ImportItem(
      {required this.type,
      required this.id,
      required this.action,
      required this.status,
      this.message = ''});
  final String type;
  final String id;
  final String action;
  final String status; // ok | done | skipped | error
  final String message;

  bool get isError => status == 'error';

  /// Left alone on purpose: identical to what is there, or skipped by `onConflict`.
  bool get isLeftAlone => status == 'skipped';

  /// A different existing value or definition is replaced.
  bool get isReplace => action == 'overwrite' && !isError;

  factory ImportItem.fromJson(Map<String, dynamic> j) => ImportItem(
        type: '${j['type'] ?? ''}',
        id: '${j['id'] ?? ''}',
        action: '${j['action'] ?? ''}',
        status: '${j['status'] ?? ''}',
        message: '${j['message'] ?? ''}',
      );
}

/// How an import should behave; the server's defaults are a dry run that fails on conflicts.
class ImportOptions {
  const ImportOptions({
    this.dryRun = true,
    this.onConflict = 'fail',
    this.targetProject,
    this.publish = false,
    this.triggers = true,
    this.projectConfig = true,
    this.tenantConfig = false,
    this.allowUnsigned = false,
  });

  final bool dryRun;
  final String onConflict; // fail | skip | overwrite
  final String? targetProject; // null: a new project is created
  final bool publish;
  final bool triggers;
  final bool projectConfig;
  final bool tenantConfig;
  final bool allowUnsigned;

  static const conflictModes = ['fail', 'skip', 'overwrite'];

  ImportOptions copyWith({
    bool? dryRun,
    String? onConflict,
    Object? targetProject = _keep,
    bool? publish,
    bool? triggers,
    bool? projectConfig,
    bool? tenantConfig,
    bool? allowUnsigned,
  }) =>
      ImportOptions(
        dryRun: dryRun ?? this.dryRun,
        onConflict: onConflict ?? this.onConflict,
        targetProject: identical(targetProject, _keep)
            ? this.targetProject
            : targetProject as String?,
        publish: publish ?? this.publish,
        triggers: triggers ?? this.triggers,
        projectConfig: projectConfig ?? this.projectConfig,
        tenantConfig: tenantConfig ?? this.tenantConfig,
        allowUnsigned: allowUnsigned ?? this.allowUnsigned,
      );

  static const Object _keep = Object();

  Map<String, dynamic> toJson() => {
        'dryRun': dryRun,
        'onConflict': onConflict,
        if (targetProject != null) 'targetProject': targetProject,
        'publish': publish,
        'triggers': triggers,
        'projectConfig': projectConfig,
        'tenantConfig': tenantConfig,
        'allowUnsigned': allowUnsigned,
      };

  /// Whether two option sets would do the same thing apart from dry-run: "Apply" is only offered for what was checked.
  bool sameAs(ImportOptions o) =>
      onConflict == o.onConflict &&
      targetProject == o.targetProject &&
      publish == o.publish &&
      triggers == o.triggers &&
      projectConfig == o.projectConfig &&
      tenantConfig == o.tenantConfig &&
      allowUnsigned == o.allowUnsigned;
}
