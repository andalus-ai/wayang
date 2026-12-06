/// Pure helpers behind the Agents form. Every function takes the agent document and returns a new one, keeping the keys the form does not know
/// about (the JSON view stays authoritative, and the server validates). No Flutter imports: unit-tested on their own.
library;

const agentRedactKinds = ['email', 'phone', 'card'];

Map<String, dynamic> _copy(Map<String, dynamic> doc) => Map<String, dynamic>.from(doc);

Map<String, dynamic> _options(Map<String, dynamic> doc) {
  final o = doc['options'];
  return o is Map ? Map<String, dynamic>.from(o) : <String, dynamic>{};
}

Map<String, dynamic> _withOption(Map<String, dynamic> doc, String key, Object? value) {
  final out = _copy(doc);
  final o = _options(doc);
  if (value == null) {
    o.remove(key);
  } else {
    o[key] = value;
  }
  if (o.isEmpty) {
    out.remove('options');
  } else {
    out['options'] = o;
  }
  return out;
}

String _text(Object? v) => v is String ? v : '';

/// Sets a text field; an empty text removes the key.
Map<String, dynamic> withText(Map<String, dynamic> doc, String key, String value) {
  final out = _copy(doc);
  if (value.trim().isEmpty) {
    out.remove(key);
  } else {
    out[key] = value;
  }
  return out;
}

/// Sets a whole-number field clamped to [min, max]; unparseable or empty text removes the key (the server then applies its default).
Map<String, dynamic> withInt(Map<String, dynamic> doc, String key, String value, int min, int max) {
  final out = _copy(doc);
  final n = int.tryParse(value.trim());
  if (n == null) {
    out.remove(key);
  } else {
    out[key] = n < min ? min : (n > max ? max : n);
  }
  return out;
}

class AgentPersonaForm {
  const AgentPersonaForm({this.role = '', this.tone = '', this.language = '', this.boundaries = const []});
  final String role;
  final String tone;
  final String language;
  final List<String> boundaries;

  bool get isEmpty => role.trim().isEmpty && tone.trim().isEmpty && language.trim().isEmpty && boundaries.every((b) => b.trim().isEmpty);

  static AgentPersonaForm read(Map<String, dynamic> doc) {
    final p = _options(doc)['persona'];
    if (p is! Map) return const AgentPersonaForm();
    final b = p['boundaries'];
    return AgentPersonaForm(
      role: _text(p['role']),
      tone: _text(p['tone']),
      language: _text(p['language']),
      boundaries: b is List ? [for (final x in b) _text(x)] : const [],
    );
  }

  /// The same block the server puts before the system prompt (AgentPersona.compose), over the raw (not yet templated) prompt.
  String compose(String systemPrompt) {
    final sb = StringBuffer();
    if (role.trim().isNotEmpty) sb.write('Role: ${role.trim()}\n');
    if (tone.trim().isNotEmpty) sb.write('Tone: ${tone.trim()}\n');
    if (language.trim().isNotEmpty) sb.write('Reply in: ${language.trim()}\n');
    final lines = [for (final b in boundaries) if (b.trim().isNotEmpty) b.trim()];
    if (lines.isNotEmpty) {
      sb.write('Boundaries (never do these):\n');
      for (final l in lines) {
        sb.write('- $l\n');
      }
    }
    if (systemPrompt.trim().isNotEmpty) sb.write('\n$systemPrompt');
    return sb.toString().trimRight();
  }
}

Map<String, dynamic> withPersona(Map<String, dynamic> doc, AgentPersonaForm p) {
  if (p.isEmpty) return _withOption(doc, 'persona', null);
  final m = <String, dynamic>{};
  if (p.role.trim().isNotEmpty) m['role'] = p.role.trim();
  if (p.tone.trim().isNotEmpty) m['tone'] = p.tone.trim();
  if (p.language.trim().isNotEmpty) m['language'] = p.language.trim();
  final lines = [for (final b in p.boundaries) if (b.trim().isNotEmpty) b.trim()];
  if (lines.isNotEmpty) m['boundaries'] = lines;
  return _withOption(doc, 'persona', m);
}

class AgentGuardrailsForm {
  const AgentGuardrailsForm({this.maxOutputChars, this.redact = const [], this.blockedTerms = const []});
  final int? maxOutputChars;
  final List<String> redact;
  final List<String> blockedTerms;

  bool get isEmpty => maxOutputChars == null && redact.isEmpty && blockedTerms.every((t) => t.trim().isEmpty);

  static AgentGuardrailsForm read(Map<String, dynamic> doc) {
    final g = _options(doc)['guardrails'];
    if (g is! Map) return const AgentGuardrailsForm();
    final r = g['redact'];
    final t = g['blockedTerms'];
    final max = g['maxOutputChars'];
    return AgentGuardrailsForm(
      maxOutputChars: max is int ? max : null,
      redact: r is List ? [for (final x in r) if (x is String) x] : const [],
      blockedTerms: t is List ? [for (final x in t) _text(x)] : const [],
    );
  }
}

Map<String, dynamic> withGuardrails(Map<String, dynamic> doc, AgentGuardrailsForm g) {
  if (g.isEmpty) return _withOption(doc, 'guardrails', null);
  final m = <String, dynamic>{};
  if (g.maxOutputChars != null) m['maxOutputChars'] = g.maxOutputChars!.clamp(1, 100000);
  final redact = [for (final k in agentRedactKinds) if (g.redact.contains(k)) k];
  if (redact.isNotEmpty) m['redact'] = redact;
  final terms = [for (final t in g.blockedTerms) if (t.trim().isNotEmpty) t.trim()];
  if (terms.isNotEmpty) m['blockedTerms'] = terms;
  return _withOption(doc, 'guardrails', m);
}

/// One editable tool. [config] is kept as the parsed JSON object so unknown settings survive.
class AgentToolForm {
  const AgentToolForm({this.name = '', this.type = '', this.description = '', this.config = const {}, this.needsApproval = false});
  final String name;
  final String type;
  final String description;
  final Map<String, dynamic> config;
  final bool needsApproval;
}

List<AgentToolForm> readTools(Map<String, dynamic> doc) {
  final t = doc['tools'];
  final approval = doc['requireApproval'];
  final approved = approval is List ? approval.whereType<String>().toSet() : <String>{};
  if (t is! List) return <AgentToolForm>[];
  return <AgentToolForm>[
    for (final x in t)
      if (x is Map)
        AgentToolForm(
          name: _text(x['name']),
          type: _text(x['type']),
          description: _text(x['description']),
          config: x['config'] is Map ? Map<String, dynamic>.from(x['config'] as Map) : const <String, dynamic>{},
          needsApproval: approved.contains(_text(x['name'])),
        ),
  ];
}

/// Writes the tool list back, and keeps `requireApproval` in step: it lists exactly the tools that need approval and
/// no name that is no longer a tool (the server rejects an unknown name).
Map<String, dynamic> withTools(Map<String, dynamic> doc, List<AgentToolForm> tools) {
  final out = _copy(doc);
  if (tools.isEmpty) {
    out.remove('tools');
    out.remove('requireApproval');
    return out;
  }
  out['tools'] = [
    for (final t in tools)
      {
        'name': t.name,
        if (t.type.trim().isNotEmpty) 'type': t.type.trim(),
        if (t.description.trim().isNotEmpty) 'description': t.description,
        if (t.config.isNotEmpty) 'config': t.config,
      },
  ];
  final approval = [for (final t in tools) if (t.needsApproval && t.name.isNotEmpty) t.name];
  if (approval.isEmpty) {
    out.remove('requireApproval');
  } else {
    out['requireApproval'] = approval;
  }
  return out;
}

/// The skill ids the agent lists (a skill is its own definition; the server resolves and checks them on validate).
List<String> readSkills(Map<String, dynamic> doc) {
  final s = doc['skills'];
  return s is List ? [for (final x in s) if (x is String && x.trim().isNotEmpty) x.trim()] : <String>[];
}

/// Writes the skill list back de-duplicated in order; an empty list removes the key.
Map<String, dynamic> withSkills(Map<String, dynamic> doc, List<String> skills) {
  final out = _copy(doc);
  final seen = <String>{};
  final ids = [for (final s in skills) if (s.trim().isNotEmpty && seen.add(s.trim())) s.trim()];
  if (ids.isEmpty) {
    out.remove('skills');
  } else {
    out['skills'] = ids;
  }
  return out;
}

final _ref = RegExp(r'\$\{(secret|config):[A-Za-z0-9_.-]{1,100}\}');
final _credentialKey = RegExp(r'(.*(secret|password|passwd|apikey|api_key|authorization|credential|cookie).*|.*tokens?)', caseSensitive: false);
final _counterKey = RegExp(r'((max|min|num).*|.*(count|limit|size))', caseSensitive: false);

/// A ready-made retrieval tool: the model supplies only the query; the knowledge base is fixed by the author.
AgentToolForm knowledgeSearchTool(String name, String knowledge) => AgentToolForm(
      name: name,
      type: 'rag-search',
      description: 'Search the "$knowledge" documents and return the most relevant passages with their sources.',
      config: {
        'knowledge': knowledge,
        'retrieval': {'method': 'bm25', 'topK': 5},
        'parameters': {
          'type': 'object',
          'properties': {
            'query': {'type': 'string', 'description': 'What to look for'},
          },
          'required': ['query'],
        },
      },
    );

/// Early hints for the form, mirroring the server's publish checks (AgentToolCheck). The server stays authoritative.
List<String> toolHints(AgentToolForm t) {
  final out = <String>[];
  if (t.name.trim().isEmpty) out.add('A tool needs a name.');
  if (t.type.trim().isEmpty) out.add('Name the connector this tool calls (type).');
  void walk(String path, Object? v, String? key) {
    if (v is Map) {
      if (key == 'parameters') return;
      v.forEach((k, x) => walk('$path.$k', x, '$k'));
    } else if (v is List) {
      for (var i = 0; i < v.length; i++) {
        walk('$path[$i]', v[i], key);
      }
    } else if (v is String) {
      final rest = v.replaceAll(_ref, '');
      if (rest.contains(r'${')) {
        out.add('$path has a malformed reference: use \${secret:NAME} or \${config:NAME}.');
      } else if (key != null && _credentialKey.hasMatch(key) && !_counterKey.hasMatch(key) && v.isNotEmpty) {
        final r = rest.trim().toLowerCase();
        final refOnly = _ref.hasMatch(v) && (r.isEmpty || r == 'bearer' || r == 'basic');
        if (!refOnly) out.add('$path looks like a credential: store it as a secret and use \${secret:NAME}.');
      }
    }
  }

  if (t.type.trim() == 'agent') {
    final a = t.config['agent'];
    if (a is! String || !RegExp(r'^[A-Za-z0-9_.-]{1,100}$').hasMatch(a.trim())) {
      out.add('Choose the agent this tool calls (config.agent).');
    }
  }
  if (t.type.trim() == 'rag-search' || t.type.trim() == 'rag-ingest') {
    final k = t.config['knowledge'];
    if (k is! String || !RegExp(r'^[A-Za-z][A-Za-z0-9_-]{0,63}$').hasMatch(k)) {
      out.add('Name the knowledge base in config.knowledge (letters, digits, - and _).');
    }
    final p = t.config['parameters'];
    if (t.type.trim() == 'rag-search' && !(p is Map && p['properties'] is Map && (p['properties'] as Map).containsKey('query'))) {
      out.add('A rag-search tool needs a "query" parameter in config.parameters.');
    }
  }
  walk('config', t.config, null);
  return out;
}

// ------------------------------------------------------------------------------------------------ skills and tool suggestions

/// The connector types the standalone runtime ships with, offered as suggestions for a tool's `type`.
const knownConnectorTypes = [
  'http', 'mcp', 'rag-search', 'rag-ingest', 'slack', 'teams', 'discord', 'telegram', 'whatsapp', 'gmail', 'smtp', 'resend', 'twilio',
  'github', 'notion', 'gcal', 'gsheets', 'airtable', 'todoist', 'linear', 'trello', 'soap',
];

/// A ready-made tool the author can add with one click and then adjust.
class ToolSuggestion {
  const ToolSuggestion(this.label, this.tool);
  final String label;
  final AgentToolForm tool;
}

Map<String, dynamic> _params(Map<String, dynamic> properties, List<String> required) =>
    {'type': 'object', 'properties': properties, 'required': required};

/// Starting points for the common tools. Credentials are never prefilled: use `${secret:NAME}` references.
List<ToolSuggestion> toolSuggestions() => [
      ToolSuggestion(
        'HTTP request',
        AgentToolForm(
          name: 'call_api',
          type: 'http',
          description: 'Call the API and return its response.',
          config: {
            'url': 'https://api.example.com/items',
            'method': 'GET',
            'timeoutMs': 10000,
            'parameters': _params({'query': {'type': 'object', 'description': 'Query-string parameters as name/value pairs'}}, []),
          },
        ),
      ),
      ToolSuggestion(
        'MCP tool',
        AgentToolForm(
          name: 'mcp_tool',
          type: 'mcp',
          description: 'Call a tool on an MCP server.',
          config: {
            'url': 'https://mcp.example.com/mcp',
            'operation': 'callTool',
            'tool': 'tool-name',
            'headers': {'Authorization': r'Bearer ${secret:MCP_TOKEN}'},
            'parameters': _params({'input': {'type': 'string', 'description': 'What to ask'}}, ['input']),
          },
        ),
      ),
      ToolSuggestion('Knowledge search', knowledgeSearchTool('search_knowledge', 'my-knowledge')),
    ];

/// One tool type the server offers (a registered connector plus whatever metadata Wayang or an extension describes for it).
class ToolTypeInfo {
  const ToolTypeInfo({required this.type, this.displayName = '', this.description = '', this.category = 'Other', this.source = 'built-in', this.template});
  final String type;
  final String displayName;
  final String description;
  final String category;
  final String source;

  /// A ready-made tool of this type, or null when only the type is known.
  final AgentToolForm? template;

  String get label => displayName.isEmpty ? type : displayName;

  /// The tool to add: the template, or a blank tool of this type.
  AgentToolForm toTool() => template ?? AgentToolForm(name: type.replaceAll('-', '_'), type: type);

  static ToolTypeInfo? fromJson(Object? j) {
    if (j is! Map || j['type'] is! String || (j['type'] as String).isEmpty) return null;
    final t = j['template'];
    AgentToolForm? template;
    if (t is Map && t['name'] is String) {
      final config = t['config'] is Map ? Map<String, dynamic>.from(t['config'] as Map) : <String, dynamic>{};
      final params = t['parameters'];
      if (params is Map && params.isNotEmpty) config['parameters'] = Map<String, dynamic>.from(params);
      template = AgentToolForm(name: t['name'] as String, type: j['type'] as String, description: _text(t['description']), config: config, needsApproval: t['needsApproval'] == true);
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

/// What the form offers when the server's tool catalog cannot be loaded (an older server): the types this Studio knows.
List<ToolTypeInfo> fallbackToolTypes() {
  final byType = {for (final s in toolSuggestions()) s.tool.type: s};
  return [
    for (final t in knownConnectorTypes)
      ToolTypeInfo(
        type: t,
        displayName: byType[t]?.label ?? t,
        category: byType.containsKey(t) ? 'Common' : 'Other',
        template: byType[t]?.tool,
      ),
  ];
}

/// [t] renamed (`name_2`, `name_3`, ...) when [existing] already has a tool of that name; the server rejects duplicate names.
AgentToolForm uniqueTool(AgentToolForm t, List<AgentToolForm> existing) {
  final names = {for (final e in existing) e.name};
  if (!names.contains(t.name)) return t;
  var n = 2;
  while (names.contains('${t.name}_$n')) {
    n++;
  }
  return AgentToolForm(name: '${t.name}_$n', type: t.type, description: t.description, config: t.config, needsApproval: t.needsApproval);
}

/// A tool another agent or skill already defines, offered for reuse.
class ReusableTool {
  const ReusableTool(this.source, this.tool);
  final String source;
  final AgentToolForm tool;
}

/// The tools of [docs] (source label to document), one entry per distinct name+type, at most [limit]. Tools without a name or type are skipped.
List<ReusableTool> reusableTools(Map<String, Map<String, dynamic>> docs, {int limit = 50}) {
  final seen = <String>{};
  final out = <ReusableTool>[];
  for (final e in docs.entries) {
    for (final t in readTools(e.value)) {
      if (t.name.trim().isEmpty || t.type.trim().isEmpty) continue;
      if (seen.add('${t.name}\u0000${t.type}') && out.length < limit) out.add(ReusableTool(e.key, t));
    }
  }
  return out;
}

/// The connector types a skill declares it needs (`requires: [{type}]`).
List<String> readRequires(Map<String, dynamic> doc) {
  final r = doc['requires'];
  return r is List ? [for (final x in r) if (x is Map && x['type'] is String && (x['type'] as String).trim().isNotEmpty) (x['type'] as String).trim()] : <String>[];
}

/// Writes the requirement list back (de-duplicated, entries for kept types keep their other keys such as `description`); empty removes the key.
Map<String, dynamic> withRequires(Map<String, dynamic> doc, List<String> types) {
  final old = <String, Map<String, dynamic>>{};
  if (doc['requires'] is List) {
    for (final x in doc['requires'] as List) {
      if (x is Map && x['type'] is String) old.putIfAbsent((x['type'] as String).trim(), () => Map<String, dynamic>.from(x));
    }
  }
  final seen = <String>{};
  final ids = [for (final t in types) if (t.trim().isNotEmpty && seen.add(t.trim())) t.trim()];
  final out = _copy(doc);
  if (ids.isEmpty) {
    out.remove('requires');
  } else {
    out['requires'] = [for (final t in ids) old[t] ?? {'type': t}];
  }
  return out;
}

const maxSkillInstructions = 20000;

/// Early hints for a skill document, mirroring the server (SkillExpander.check); the server stays authoritative.
List<String> skillHints(Map<String, dynamic> doc) {
  final out = <String>[];
  final ins = doc['instructions'];
  if (ins is! String || ins.trim().isEmpty) {
    out.add('Instructions are required: tell the agent what to do and when.');
  } else if (ins.length > maxSkillInstructions) {
    out.add('Instructions are ${ins.length} characters; the limit is $maxSkillInstructions.');
  }
  final names = <String>{};
  for (final t in readTools(doc)) {
    if (t.name.isNotEmpty && !names.add(t.name)) out.add('The tool name "${t.name}" is used twice.');
  }
  for (final r in readRequires(doc)) {
    if (!RegExp(r'^[a-z][a-z0-9-]{0,63}$').hasMatch(r)) out.add('"$r" is not a connector type (lowercase letters, digits and "-").');
  }
  return out;
}

/// How the skill is added to an agent's prompt (same shape as the server).
String skillPreview(Map<String, dynamic> doc, String id) {
  final name = doc['name'] is String && (doc['name'] as String).trim().isNotEmpty ? doc['name'] as String : id;
  final ins = doc['instructions'] is String ? (doc['instructions'] as String).trim() : '';
  return '## Skill: $name\n$ins';
}
