import '../agent/agent_tool_form.dart';

/// One tool type the server offers (a registered connector plus whatever metadata Wayang or an extension describes for it).
class ToolTypeInfo {
  const ToolTypeInfo({
    required this.type,
    this.displayName = '',
    this.description = '',
    this.category = 'Other',
    this.source = 'built-in',
    this.template,
  });
  final String type;
  final String displayName;
  final String description;
  final String category;
  final String source;

  /// A ready-made tool of this type, or null when only the type is known.
  final AgentToolForm? template;

  String get label => displayName.isEmpty ? type : displayName;

  /// The tool to add: the template, or a blank tool of this type.
  AgentToolForm toTool() =>
      template ?? AgentToolForm(name: type.replaceAll('-', '_'), type: type);

  static ToolTypeInfo? fromJson(Object? j) {
    if (j is! Map || j['type'] is! String || (j['type'] as String).isEmpty)
      return null;
    final t = j['template'];
    AgentToolForm? template;
    if (t is Map && t['name'] is String) {
      final config = t['config'] is Map
          ? Map<String, dynamic>.from(t['config'] as Map)
          : <String, dynamic>{};
      final params = t['parameters'];
      if (params is Map && params.isNotEmpty)
        config['parameters'] = Map<String, dynamic>.from(params);
      template = AgentToolForm(
        name: t['name'] as String,
        type: j['type'] as String,
        description: _text(t['description']),
        config: config,
        needsApproval: t['needsApproval'] == true,
      );
    }
    return ToolTypeInfo(
      type: j['type'] as String,
      displayName: _text(j['displayName']),
      description: _text(j['description']),
      category: _text(j['category']).isEmpty ? 'Other' : _text(j['category']),
      source: _text(j['source']).isEmpty ? 'built-in' : _text(j['source']),
      template: template,
    );
  }
}

String _text(Object? value) => value is String ? value : '';
