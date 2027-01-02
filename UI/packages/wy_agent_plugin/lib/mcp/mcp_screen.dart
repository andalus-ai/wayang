import 'dart:convert';

import 'package:material_ui/material_ui.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:wy_core/wy_core.dart';
import 'package:wds/wds.dart';

import 'mcp_edit.dart';
import 'mcp_host.dart';
import 'mcp_models.dart';

String _mcpErrorText(Object error) => error.toString();

Map<String, dynamic>? _parseMcpJsonObject(String source) {
  if (source.trim().isEmpty) return <String, dynamic>{};
  try {
    final value = jsonDecode(source);
    return value is Map ? Map<String, dynamic>.from(value) : null;
  } catch (_) {
    return null;
  }
}

Future<bool> _confirmMcpAction(
  BuildContext context, {
  required String title,
  required String message,
  required String confirmLabel,
}) async =>
    await showDialog<bool>(
      context: context,
      builder: (dialogContext) => AlertDialog(
        title: Text(title),
        content: Text(message),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(dialogContext, false),
            child: const Text('Cancel'),
          ),
          ElevatedButton(
            onPressed: () => Navigator.pop(dialogContext, true),
            child: Text(confirmLabel),
          ),
        ],
      ),
    ) ??
    false;

final mcpServersProvider = FutureProvider.autoDispose<List<McpServerInfo>>(
  (ref) => ref.watch(mcpHostProvider).listServers(),
);

/// MCP servers generated from an OpenAPI / Swagger document. Any MCP client can use the endpoint; workflows call a tool
/// with a service task (connector `mcp`).
class McpScreen extends ConsumerStatefulWidget {
  const McpScreen({super.key});

  @override
  ConsumerState<McpScreen> createState() => _McpScreenState();
}

class _McpScreenState extends ConsumerState<McpScreen> {
  String _query = '';

  @override
  Widget build(BuildContext context) {
    final servers = ref.watch(mcpServersProvider);
    return Padding(
      padding: const EdgeInsets.all(20),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          WdsPageHeader(
            title: 'MCP servers',
            description: 'Turn an OpenAPI / Swagger spec into an MCP server. Read-only operations by default.',
            actions: [
              WdsIconButton(
                tooltip: 'Refresh',
                onPressed: () => ref.invalidate(mcpServersProvider),
                icon: Icons.refresh_rounded,
              ),
              WdsButton(
                label: 'Import OpenAPI',
                icon: Icons.add_rounded,
                onPressed: () async {
                  final done = await showDialog<bool>(
                    context: context,
                    builder: (_) => const _ImportDialog(),
                  );
                  if (done == true) ref.invalidate(mcpServersProvider);
                },
              ),
            ],
          ),
          const SizedBox(height: 16),
          Expanded(
            child: servers.when(
              loading: () => const LoadingView(),
              error: (e, _) => ErrorView(
                message: _mcpErrorText(e),
                onPressed: () {},
                onRetry: () => ref.invalidate(mcpServersProvider),
              ),
              data: (list) => list.isEmpty
                  ? const WdsEmptyState(
                      icon: Icons.hub_outlined,
                      title: 'No MCP servers',
                      description: 'Import an OpenAPI document to create one.',
                    )
                  : _serverCatalog(list),
            ),
          ),
        ],
      ),
    );
  }

  Widget _serverCatalog(List<McpServerInfo> servers) {
    final query = _query.trim().toLowerCase();
    final filtered = filterMcpServers(servers, query: query);

    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Padding(
          padding: const EdgeInsets.only(bottom: 12),
          child: TextField(
            key: const ValueKey('mcp-server-search'),
            onChanged: (value) => setState(() => _query = value),
            decoration: InputDecoration(
              hintText: 'Search servers by name, title or URL',
              prefixIcon: const Icon(Icons.search_rounded),
              suffixIcon: _query.isEmpty
                  ? null
                  : IconButton(
                      tooltip: 'Clear search',
                      onPressed: () => setState(() => _query = ''),
                      icon: const Icon(Icons.close_rounded),
                    ),
              isDense: true,
              border: const OutlineInputBorder(),
            ),
          ),
        ),
        Padding(
          padding: const EdgeInsets.only(bottom: 8),
          child: Text(
            query.isEmpty
                ? '${servers.length} MCP server${servers.length == 1 ? '' : 's'}'
                : '${filtered.length} of ${servers.length} MCP servers',
            style: const TextStyle(fontSize: 11, color: AppColors.textMutedDark),
          ),
        ),
        Expanded(
          child: filtered.isEmpty
              ? const WdsEmptyState(
                  icon: Icons.search_off_rounded,
                  title: 'No matching MCP servers',
                  description: 'Try another server name, title or base URL.',
                )
              : ListView(
                  children: [for (final server in filtered) _ServerCard(s: server)],
                ),
        ),
      ],
    );
  }

}

class _ServerCard extends ConsumerWidget {
  const _ServerCard({required this.s});
  final McpServerInfo s;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    return WdsSurface(
      padding: EdgeInsets.zero,
      child: ExpansionTile(
        leading: const Icon(Icons.hub_rounded),
        title: Text(
          s.id,
          style: const TextStyle(
            fontFamily: 'monospace',
            fontWeight: FontWeight.w600,
          ),
        ),
        subtitle: Text(
          '${s.title} · ${s.tools.length} tools · ${s.baseUrl}',
          style: const TextStyle(fontSize: 11),
        ),
        childrenPadding: const EdgeInsets.fromLTRB(16, 0, 16, 12),
        expandedCrossAxisAlignment: CrossAxisAlignment.start,
        onExpansionChanged: (_) {},
        children: [
          Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              const Text('MCP endpoint', style: TextStyle(fontWeight: FontWeight.w600, fontSize: 12)),
              const SizedBox(height: 4),
              Row(
                children: [
                  Expanded(
                    child: SelectableText(
                      s.endpoint,
                      style: const TextStyle(fontFamily: 'monospace', fontSize: 11),
                    ),
                  ),
                  IconButton(
                    tooltip: 'Copy endpoint',
                    icon: const Icon(Icons.copy_rounded, size: 16),
                    onPressed: () async {
                      await Clipboard.setData(ClipboardData(text: s.endpoint));
                      if (context.mounted) showToast(context, 'Endpoint copied');
                    },
                  ),
                ],
              ),
              const Text(
                'Transport: HTTP POST · Client authentication: Wayang bearer token',
                style: TextStyle(fontSize: 11, color: AppColors.textMutedDark),
              ),
              const SizedBox(height: 8),
              const Text(
                'This is configuration metadata, not a connection test. It does not confirm endpoint reachability or client authentication.',
                style: TextStyle(fontSize: 11, color: AppColors.textMutedDark),
              ),
            ],
          ),
          const Divider(height: 20),
          _ToolList(id: s.id),
          Row(
            children: [
              if (s.sourceUrl != null && s.sourceUrl!.isNotEmpty)
                OutlinedButton.icon(
                  onPressed: () async {
                    final confirmed = await _confirmMcpAction(
                      context,
                      title: 'Re-import ${s.id} from its OpenAPI URL?',
                      message:
                          'This regenerates the server tool catalog from the current source document. Operations may be added, changed, or removed; agents that refer to renamed or removed tools may stop working. Continue only if you are ready to review the regenerated catalog.',
                      confirmLabel: 'Re-import',
                    );
                    if (!confirmed || !context.mounted) return;
                    try {
                      final n = await ref
                          .read(mcpHostProvider)
                          .refreshServer(s.id);
                      ref.invalidate(mcpServersProvider);
                      if (context.mounted) {
                        showToast(
                          context,
                          'Regenerated: ${n.tools.length} tools. Review the updated catalog before using it.',
                        );
                      }
                    } catch (e) {
                      if (context.mounted) {
                        showToast(context, _mcpErrorText(e), isError: true);
                      }
                    }
                  },
                  icon: const Icon(Icons.sync_rounded, size: 16),
                  label: const Text('Re-import from URL'),
                ),
              const Spacer(),
              TextButton.icon(
                onPressed: () async {
                  final ok = await _confirmMcpAction(
                    context,
                    title: 'Delete ${s.id}?',
                    message: 'Clients using its endpoint will stop working.',
                    confirmLabel: 'Delete',
                  );
                  if (!ok) return;
                  try {
                    await ref.read(mcpHostProvider).deleteServer(s.id);
                    ref.invalidate(mcpServersProvider);
                  } catch (e) {
                    if (context.mounted) {
                      showToast(context, _mcpErrorText(e), isError: true);
                    }
                  }
                },
                icon: const Icon(Icons.delete_outline_rounded, size: 16),
                label: const Text('Delete'),
              ),
            ],
          ),
        ],
      ),
    );
  }
}

/// The list call omits tools, so the detail is fetched when a card is expanded (once, not on every rebuild).
class _ToolList extends ConsumerStatefulWidget {
  const _ToolList({required this.id});
  final String id;

  @override
  ConsumerState<_ToolList> createState() => _ToolListState();
}

class _ToolListState extends ConsumerState<_ToolList> {
  late final Future<McpServerInfo> _future = ref
      .read(mcpHostProvider)
      .getServer(widget.id);

  @override
  Widget build(BuildContext context) {
    return FutureBuilder<McpServerInfo>(
      future: _future,
      builder: (context, snap) {
        if (snap.connectionState != ConnectionState.done) {
          return const Padding(
            padding: EdgeInsets.all(12),
            child: LinearProgressIndicator(),
          );
        }
        if (snap.hasError) {
          return Text(
            _mcpErrorText(snap.error!),
            style: const TextStyle(fontSize: 12),
          );
        }
        return _Tools(info: snap.data!);
      },
    );
  }
}

List<McpServerInfo> filterMcpServers(
  List<McpServerInfo> servers, {
  String query = '',
}) {
  final normalized = query.trim().toLowerCase();
  if (normalized.isEmpty) return List<McpServerInfo>.unmodifiable(servers);
  return servers.where((server) => [
    server.id,
    server.title,
    server.baseUrl,
  ].any((value) => value.toLowerCase().contains(normalized))).toList();
}

class McpToolRiskSummary {
  const McpToolRiskSummary({
    required this.total,
    required this.readOnly,
    required this.writes,
    required this.destructive,
  });

  final int total;
  final int readOnly;
  final int writes;
  final int destructive;

  factory McpToolRiskSummary.fromTools(List<McpToolInfo> tools) {
    final readOnly = tools.where((tool) => tool.readOnly).length;
    final destructive =
        tools.where((tool) => !tool.readOnly && tool.destructive).length;
    return McpToolRiskSummary(
      total: tools.length,
      readOnly: readOnly,
      writes: tools.length - readOnly - destructive,
      destructive: destructive,
    );
  }
}

class _McpToolReviewSummary extends StatelessWidget {
  const _McpToolReviewSummary({required this.tools});
  final List<McpToolInfo> tools;

  @override
  Widget build(BuildContext context) {
    final summary = McpToolRiskSummary.fromTools(tools);
    return WdsSurface(
      padding: const EdgeInsets.all(12),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(
            'Tool access review · ${summary.total} total',
            style: const TextStyle(fontWeight: FontWeight.w600, fontSize: 12),
          ),
          const SizedBox(height: 6),
          Wrap(
            spacing: 6,
            runSpacing: 4,
            children: [
              WdsBadge(
                label: 'Read-only · ${summary.readOnly}',
                tone: WdsBadgeTone.success,
                dense: true,
              ),
              WdsBadge(
                label: 'Writes / unclassified · ${summary.writes}',
                tone: WdsBadgeTone.warning,
                dense: true,
              ),
              WdsBadge(
                label: 'Destructive · ${summary.destructive}',
                tone: WdsBadgeTone.danger,
                dense: true,
              ),
            ],
          ),
          const SizedBox(height: 6),
          const Text(
            'Review each operation before binding it to an agent. These counts use the imported MCP annotations; missing or incomplete annotations are treated conservatively as writes. An annotation is a hint, not an authorization or safety guarantee.',
            style: TextStyle(fontSize: 11, color: AppColors.textMutedDark),
          ),
        ],
      ),
    );
  }
}

enum McpToolScope { all, readOnly, writes, destructive }

List<McpToolInfo> filterMcpTools(
  List<McpToolInfo> tools, {
  String query = '',
  McpToolScope scope = McpToolScope.all,
}) {
  final normalized = query.trim().toLowerCase();
  return tools.where((tool) {
    final scopeMatches = switch (scope) {
      McpToolScope.all => true,
      McpToolScope.readOnly => tool.readOnly,
      McpToolScope.writes => !tool.readOnly && !tool.destructive,
      McpToolScope.destructive => tool.destructive,
    };
    if (!scopeMatches) return false;
    if (normalized.isEmpty) return true;
    return [
      tool.name,
      tool.description,
      ...tool.args,
    ].any((value) => value.toLowerCase().contains(normalized));
  }).toList();
}

class _Tools extends StatefulWidget {
  const _Tools({required this.info});
  final McpServerInfo info;

  @override
  State<_Tools> createState() => _ToolsState();
}

class _ToolsState extends State<_Tools> {
  String _query = '';
  McpToolScope _scope = McpToolScope.all;

  @override
  Widget build(BuildContext context) {
    final info = widget.info;
    final visible = filterMcpTools(info.tools, query: _query, scope: _scope);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        _McpToolReviewSummary(tools: info.tools),
        const SizedBox(height: 10),
        if (info.security.isNotEmpty) ...[
          const Text('Declared API security', style: TextStyle(fontWeight: FontWeight.w600, fontSize: 12)),
          const SizedBox(height: 4),
          Text(info.security.join(' · '), style: const TextStyle(fontSize: 11)),
          const Text(
            'These schemes come from the imported API description. They do not confirm that credentials are configured, valid, or authorized.',
            style: TextStyle(fontSize: 11, color: AppColors.textMutedDark),
          ),
          const SizedBox(height: 8),
        ] else ...[
          const Text(
            'No API security schemes were declared in the imported specification. Verify the target API access requirements before exposing tools.',
            style: TextStyle(fontSize: 11, color: AppColors.textMutedDark),
          ),
          const SizedBox(height: 8),
        ],
        if (info.tools.length > 5) ...[
          const SizedBox(height: 8),
          TextField(
            key: const ValueKey('mcp-tool-search'),
            onChanged: (value) => setState(() => _query = value),
            decoration: const InputDecoration(
              hintText: 'Search tools, descriptions or arguments',
              prefixIcon: Icon(Icons.search_rounded, size: 18),
              isDense: true,
              border: OutlineInputBorder(),
            ),
          ),
          const SizedBox(height: 8),
          Wrap(
            spacing: 6,
            runSpacing: 4,
            children: [
              for (final entry in [
                (McpToolScope.all, 'All'),
                (McpToolScope.readOnly, 'Read-only'),
                (McpToolScope.writes, 'Writes'),
                (McpToolScope.destructive, 'Destructive'),
              ])
                FilterChip(
                  label: Text(entry.$2),
                  selected: _scope == entry.$1,
                  onSelected: (_) => setState(() => _scope = entry.$1),
                  visualDensity: VisualDensity.compact,
                ),
            ],
          ),
          Padding(
            padding: const EdgeInsets.only(top: 6),
            child: Text(
              '${visible.length} of ${info.tools.length} tools',
              style: const TextStyle(fontSize: 11, color: AppColors.textMutedDark),
            ),
          ),
        ],
        if (visible.isEmpty)
          const Padding(
            padding: EdgeInsets.symmetric(vertical: 12),
            child: Text(
              'No tools match this search or filter.',
              style: TextStyle(fontSize: 12, color: AppColors.textMutedDark),
            ),
          ),
        for (final t in visible)
          ListTile(
            dense: true,
            contentPadding: EdgeInsets.zero,
            title: Row(
              children: [
                Text(
                  t.name,
                  style: const TextStyle(
                    fontFamily: 'monospace',
                    fontWeight: FontWeight.w600,
                  ),
                ),
                const SizedBox(width: 8),
                WdsBadge(
                  label: t.readOnly
                      ? 'read-only'
                      : (t.destructive ? 'destructive' : 'writes'),
                  tone: t.readOnly
                      ? WdsBadgeTone.success
                      : (t.destructive
                            ? WdsBadgeTone.danger
                            : WdsBadgeTone.warning),
                  dense: true,
                ),
              ],
            ),
            subtitle: Text(
              '${t.args.isEmpty ? 'no arguments' : t.args.join(', ')}\n${t.description.split('\n').first}',
              style: const TextStyle(fontSize: 11),
            ),
            isThreeLine: true,
          ),
        if (info.warnings.isNotEmpty) ...[
          const SizedBox(height: 6),
          const Text(
            'Warnings',
            style: TextStyle(fontWeight: FontWeight.w600, fontSize: 12),
          ),
          for (final w in info.warnings.take(10))
            Text('• $w', style: const TextStyle(fontSize: 11)),
        ],
      ],
    );
  }
}

class _ImportDialog extends ConsumerStatefulWidget {
  const _ImportDialog();

  @override
  ConsumerState<_ImportDialog> createState() => _ImportDialogState();
}

class _ImportDialogState extends ConsumerState<_ImportDialog> {
  final _id = TextEditingController();
  final _url = TextEditingController();
  final _spec = TextEditingController();
  final _baseUrl = TextEditingController();
  final _headers = TextEditingController();
  final _tags = TextEditingController();
  final _paths = TextEditingController();
  final _methods = <String>{'GET'};
  bool _useUrl = true;
  bool _busy = false;
  String? _error;
  McpServerInfo? _preview;

  @override
  void initState() {
    super.initState();
    for (final c in [_url, _spec, _baseUrl, _headers, _tags, _paths]) {
      c.addListener(_stale);
    }
  }

  /// The preview shows what the inputs produced; once they change it no longer applies, so Create is disabled until previewed again.
  void _stale() {
    if (_preview != null) setState(() => _preview = null);
  }

  @override
  void dispose() {
    for (final c in [_id, _url, _spec, _baseUrl, _headers, _tags, _paths]) {
      c.dispose();
    }
    super.dispose();
  }

  List<String> _csv(TextEditingController c) => [
    for (final x in c.text.split(','))
      if (x.trim().isNotEmpty) x.trim(),
  ];

  Map<String, dynamic>? _request() {
    final headers = _parseMcpJsonObject(_headers.text);
    if (headers == null) {
      setState(
        () => _error = 'Headers must be a JSON object, e.g. {"Authorization": "Bearer \${secret:PETS_TOKEN}"}',
      );
      return null;
    }
    if (_useUrl ? _url.text.trim().isEmpty : _spec.text.trim().isEmpty) {
      setState(
        () => _error = _useUrl ? 'Enter the spec URL' : 'Paste the spec',
      );
      return null;
    }
    if (_methods.isEmpty) {
      setState(() => _error = 'Pick at least one HTTP method.');
      return null;
    }
    final badPath = pathPatternProblem(_csv(_paths));
    if (badPath != null) {
      setState(() => _error = 'Only paths: $badPath');
      return null;
    }
    return {
      if (_useUrl) 'specUrl': _url.text.trim() else 'spec': _spec.text,
      if (_baseUrl.text.trim().isNotEmpty) 'baseUrl': _baseUrl.text.trim(),
      if (headers.isNotEmpty) 'headers': headers,
      'methods': _methods.toList(),
      if (_csv(_tags).isNotEmpty) 'includeTags': _csv(_tags),
      if (_csv(_paths).isNotEmpty) 'includePaths': _csv(_paths),
    };
  }

  Future<void> _run(bool create) async {
    final req = _request();
    if (req == null) return;
    if (create) {
      final existing =
          ref.read(mcpServersProvider).value?.map((x) => x.id) ??
          const <String>[];
      final idProblem = mcpServerIdProblem(_id.text, existing);
      if (idProblem != null) return setState(() => _error = idProblem);
    }
    if (_busy) return;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final host = ref.read(mcpHostProvider);
      if (create) {
        await host.createServer(_id.text.trim(), req);
        if (mounted) Navigator.pop(context, true);
      } else {
        final p = await host.previewServer(req);
        if (mounted) setState(() => _preview = p);
      }
    } catch (e) {
      if (mounted) setState(() => _error = _mcpErrorText(e));
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    return AlertDialog(
      title: const Text('Import OpenAPI / Swagger'),
      content: SizedBox(
        width: 640,
        child: SingleChildScrollView(
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              SegmentedButton<bool>(
                segments: const [
                  ButtonSegment(value: true, label: Text('From URL')),
                  ButtonSegment(value: false, label: Text('Paste spec')),
                ],
                selected: {_useUrl},
                onSelectionChanged: (v) => setState(() {
                  _useUrl = v.first;
                  _preview = null;
                }),
              ),
              const SizedBox(height: 10),
              if (_useUrl)
                TextField(
                  controller: _url,
                  decoration: const InputDecoration(
                    labelText:
                        'Spec URL (OpenAPI 3.x or Swagger 2.0, JSON or YAML)',
                  ),
                )
              else
                TextField(
                  controller: _spec,
                  maxLines: 8,
                  style: const TextStyle(fontFamily: 'monospace', fontSize: 12),
                  decoration: const InputDecoration(
                    labelText: 'Spec (JSON or YAML)',
                    alignLabelWithHint: true,
                  ),
                ),
              const SizedBox(height: 10),
              TextField(
                controller: _baseUrl,
                decoration: const InputDecoration(
                  labelText:
                      'Base URL (only if the spec has none or a relative one)',
                ),
              ),
              const SizedBox(height: 10),
              TextField(
                controller: _headers,
                maxLines: 2,
                style: const TextStyle(fontFamily: 'monospace', fontSize: 12),
                decoration: const InputDecoration(
                  labelText: 'Credential headers (JSON; values must be \${secret:NAME})',
                ),
              ),
              const SizedBox(height: 10),
              Wrap(
                spacing: 8,
                children: [
                  for (final m in const [
                    'GET',
                    'POST',
                    'PUT',
                    'PATCH',
                    'DELETE',
                  ])
                    FilterChip(
                      label: Text(m),
                      selected: _methods.contains(m),
                      onSelected: (v) => setState(() {
                        v ? _methods.add(m) : _methods.remove(m);
                        _preview = null;
                      }),
                    ),
                ],
              ),
              const Padding(
                padding: EdgeInsets.only(top: 4),
                child: Text(
                  'Only GET is on by default. Write methods let an agent change data in the target system.',
                  style: TextStyle(fontSize: 11),
                ),
              ),
              const SizedBox(height: 10),
              Row(
                children: [
                  Expanded(
                    child: TextField(
                      controller: _tags,
                      decoration: const InputDecoration(
                        labelText: 'Only tags (comma separated)',
                      ),
                    ),
                  ),
                  const SizedBox(width: 10),
                  Expanded(
                    child: TextField(
                      controller: _paths,
                      decoration: const InputDecoration(
                        labelText: 'Only paths (regex, comma separated)',
                      ),
                    ),
                  ),
                ],
              ),
              if (_error != null) ...[
                const SizedBox(height: 8),
                Text(
                  _error!,
                  style: TextStyle(
                    color: Theme.of(context).colorScheme.error,
                    fontSize: 12,
                  ),
                ),
              ],
              if (_preview != null) ...[
                const Divider(height: 24),
                Text(
                  '${_preview!.title} → ${_preview!.tools.length} tools · ${_preview!.baseUrl}',
                  style: const TextStyle(fontWeight: FontWeight.w600),
                ),
                _Tools(info: _preview!),
                const SizedBox(height: 8),
                TextField(
                  controller: _id,
                  decoration: const InputDecoration(
                    labelText: 'Server id (letters, digits, _ -)',
                  ),
                ),
              ],
            ],
          ),
        ),
      ),
      actions: [
        TextButton(
          onPressed: _busy ? null : () => Navigator.pop(context, false),
          child: const Text('Cancel'),
        ),
        OutlinedButton(
          onPressed: _busy ? null : () => _run(false),
          child: Text(_busy && _preview == null ? 'Working…' : 'Preview'),
        ),
        ElevatedButton(
          onPressed: _busy || _preview == null ? null : () => _run(true),
          child: const Text('Create'),
        ),
      ],
    );
  }
}
