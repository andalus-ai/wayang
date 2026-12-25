import '../models/import_export.dart';

/// Workspace bundles and settings, as the Studio shows them. Pure Dart: the server is the authority on every rule here
/// (see `docs/WORKSPACE.md`); this only reads its answers and builds its requests.

/// A line for the import preview: what is in a bundle, without parsing its definitions.
String bundleSummary(Map<String, dynamic> bundle) {
  int n(Object? v) => v is List ? v.length : 0;
  final cfg = bundle['config'];
  final settings = cfg is Map ? n2(cfg['project']) + n2(cfg['tenant']) : 0;
  final name =
      (bundle['project'] is Map ? (bundle['project'] as Map)['name'] : null) ??
          'workspace';
  return '$name: ${n(bundle['definitions'])} definition(s), ${n(bundle['triggers'])} trigger(s), $settings setting(s)';
}

int n2(Object? v) => v is Map ? v.length : 0;

/// Whether [text] is worth sending as a bundle at all (the server checks the format and integrity).
bool looksLikeBundle(Map<String, dynamic> m) =>
    m['format'] == 'wayang.workspace' && m['formatVersion'] != null;

/// `kind:id` selectors from free text (commas, spaces or new lines between them): trimmed, lower-cased, no blanks, no repeats.
List<String> parseSelectors(String text) => <String>{
      for (final s in text.split(RegExp(r'[,\s]+')))
        if (s.trim().isNotEmpty) s.trim().toLowerCase(),
    }.toList();

/// Whether a bundle only holds definitions that [selectors] name. A server that does not know the `only` parameter ignores it and sends
/// everything: this tells Studio so, instead of letting a person believe the bundle is narrowed.
bool selectionHonoured(Map<String, dynamic> bundle, List<String> selectors) {
  if (selectors.isEmpty) return true;
  final defs = bundle['definitions'];
  if (defs is! List) return true;
  for (final d in defs) {
    if (d is! Map) continue;
    final key = '${d['kind']}:${d['id']}'.toLowerCase();
    if (!selectors.contains(key)) return false;
  }
  return true;
}

/// One line about what a bundle holds, for showing before it is sent or after it is exported: project, definitions by kind, triggers, what
/// the target must provide, and whether it is signed. Reads only what is there; nothing is checked (the server does that).
String bundleDigest(Map<String, dynamic> b) {
  int count(Object? v) => v is List ? v.length : 0;
  final parts = <String>[];
  final project = b['project'];
  final name = project is Map ? project['name'] : null;
  if (name is String && name.trim().isNotEmpty) parts.add(name.trim());
  final byKind = <String, int>{};
  final defs = b['definitions'];
  if (defs is List) {
    for (final d in defs) {
      if (d is Map && d['kind'] is String) {
        byKind.update((d['kind'] as String).toLowerCase(), (n) => n + 1,
            ifAbsent: () => 1);
      }
    }
  }
  final total = count(defs);
  parts.add(
      '$total definition${total == 1 ? '' : 's'}${byKind.isEmpty ? '' : ' (${byKind.entries.map((e) => '${e.value} ${e.key}').join(', ')})'}');
  final t = count(b['triggers']);
  if (t > 0) parts.add('$t trigger${t == 1 ? '' : 's'}');
  final req = b['requires'];
  if (req is Map) {
    final secrets = req['secrets'];
    if (secrets is List && secrets.isNotEmpty) {
      parts.add('needs secrets: ${secrets.whereType<String>().join(', ')}');
    }
    final cfg = req['config'];
    if (cfg is List && cfg.isNotEmpty) {
      parts.add('needs settings: ${cfg.whereType<String>().join(', ')}');
    }
  }
  final integrity = b['integrity'];
  parts.add(
      integrity is Map && integrity['hmac'] is String ? 'signed' : 'unsigned');
  return parts.join(' · ');
}

/// What an import with [o] can do that is hard to undo, as short sentences for a confirmation; empty when nothing needs one.
List<String> applyWarnings(ImportOptions o) => [
      if (o.onConflict == 'overwrite')
        'Existing definitions with the same id are overwritten.',
      if (o.tenantConfig) 'Tenant-wide settings are replaced for everyone.',
      if (o.allowUnsigned) 'The bundle is accepted without a signature check.',
    ];
