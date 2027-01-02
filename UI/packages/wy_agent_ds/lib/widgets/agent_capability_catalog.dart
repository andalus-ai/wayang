import 'package:material_ui/material_ui.dart';
import 'package:wy_agent_core/agent/agent_catalog.dart';
import 'package:wy_agent_core/agent/agent_node.dart';
import 'package:wy_agent_core/agent/agent_tool_catalog_item.dart';

/// Catalog and configured-reference controls for the Agent Blueprint.
///
/// The widget owns no repository/provider access and never edits the document.
/// All mutations are delegated to the definition editor's shared draft session.
class AgentCapabilityCatalog extends StatefulWidget {
  const AgentCapabilityCatalog({
    super.key,
    required this.toolCatalog,
    required this.skillCatalog,
    required this.configuredTools,
    required this.configuredSkills,
    required this.onAddTool,
    required this.onRemoveTool,
    required this.onAddSkill,
    required this.onRemoveSkill,
  });

  final Future<List<AgentToolCatalogItem>> toolCatalog;
  final Future<List<String>> skillCatalog;
  final List<AgentNode> configuredTools;
  final List<AgentNode> configuredSkills;
  final ValueChanged<String> onAddTool;
  final ValueChanged<int> onRemoveTool;
  final ValueChanged<String> onAddSkill;
  final ValueChanged<int> onRemoveSkill;

  @override
  State<AgentCapabilityCatalog> createState() => _AgentCapabilityCatalogState();
}

class _AgentCapabilityCatalogState extends State<AgentCapabilityCatalog> {
  String _toolQuery = '';
  String _skillQuery = '';
  final _toolSearchController = TextEditingController();
  final _skillSearchController = TextEditingController();

  @override
  void dispose() {
    _toolSearchController.dispose();
    _skillSearchController.dispose();
    super.dispose();
  }

  bool _matches(String query, Iterable<String> values) {
    final normalized = query.trim().toLowerCase();
    return normalized.isEmpty ||
        values.any((value) => value.toLowerCase().contains(normalized));
  }

  Widget _searchField({
    required String key,
    required String hint,
    required String query,
    required TextEditingController controller,
    required ValueChanged<String> onChanged,
  }) {
    return Padding(
      padding: const EdgeInsets.only(top: 8, bottom: 4),
      child: TextField(
        key: ValueKey(key),
        controller: controller,
        onChanged: onChanged,
        decoration: InputDecoration(
          hintText: hint,
          prefixIcon: const Icon(Icons.search_rounded, size: 18),
          suffixIcon: query.isEmpty
              ? null
              : IconButton(
                  tooltip: 'Clear search',
                  onPressed: () {
                    controller.clear();
                    onChanged('');
                  },
                  icon: const Icon(Icons.close_rounded, size: 18),
                ),
          isDense: true,
          border: const OutlineInputBorder(),
        ),
      ),
    );
  }

  Widget _toolCatalogItem(AgentToolCatalogItem entry) {
    final tile = ListTile(
      dense: true,
      contentPadding: EdgeInsets.zero,
      title: Text(entry.label),
      subtitle: Text(
        [
          entry.category,
          entry.type,
          if (entry.source.isNotEmpty) entry.source,
          if (entry.description.isNotEmpty) entry.description,
        ].join(' · '),
        maxLines: 2,
        overflow: TextOverflow.ellipsis,
      ),
      trailing: IconButton(
        key: ValueKey('blueprint-add-tool-${entry.type}'),
        tooltip: 'Add ${entry.label}',
        onPressed: () => widget.onAddTool(entry.type),
        icon: const Icon(Icons.add_circle_outline),
      ),
    );
    return Draggable<AgentCatalogDragData>(
      key: ValueKey('blueprint-drag-tool-${entry.type}'),
      data: AgentCatalogDragData(
        kind: AgentCatalogItemKind.tool,
        identifier: entry.type,
        label: entry.label,
      ),
      feedback: _dragFeedback(entry.label, Icons.extension_outlined),
      childWhenDragging: Opacity(opacity: .45, child: tile),
      child: tile,
    );
  }

  Widget _skillCatalogItem(String id) {
    final tile = ListTile(
      dense: true,
      contentPadding: EdgeInsets.zero,
      title: Text(id),
      trailing: IconButton(
        key: ValueKey('blueprint-add-skill-$id'),
        tooltip: 'Attach $id',
        onPressed: () => widget.onAddSkill(id),
        icon: const Icon(Icons.add_circle_outline),
      ),
    );
    return Draggable<AgentCatalogDragData>(
      key: ValueKey('blueprint-drag-skill-$id'),
      data: AgentCatalogDragData(
        kind: AgentCatalogItemKind.skill,
        identifier: id,
        label: id,
      ),
      feedback: _dragFeedback(id, Icons.auto_awesome_outlined),
      childWhenDragging: Opacity(opacity: .45, child: tile),
      child: tile,
    );
  }

  Widget _dragFeedback(String label, IconData icon) {
    return Material(
      elevation: 6,
      borderRadius: BorderRadius.circular(10),
      child: ConstrainedBox(
        constraints: const BoxConstraints(maxWidth: 240),
        child: Padding(
          padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 10),
          child: Row(
            mainAxisSize: MainAxisSize.min,
            children: [
              Icon(icon, size: 18),
              const SizedBox(width: 8),
              Flexible(
                child: Text(
                  label,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    return Card(
      margin: EdgeInsets.zero,
      child: Padding(
        padding: const EdgeInsets.all(12),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Row(
              children: [
                Icon(
                  Icons.widgets_outlined,
                  color: Theme.of(context).colorScheme.primary,
                  size: 18,
                ),
                const SizedBox(width: 8),
                Expanded(
                  child: Text(
                    'Capability catalog',
                    style: Theme.of(context).textTheme.titleSmall,
                  ),
                ),
                Text(
                  '${widget.configuredTools.length + widget.configuredSkills.length} added',
                  style: Theme.of(context).textTheme.labelSmall,
                ),
              ],
            ),
            const SizedBox(height: 4),
            Text(
              'Add tools and published skills. A reference does not install a plugin, connect a service, provide credentials or grant permission.',
              style: Theme.of(context).textTheme.bodySmall,
            ),
            const SizedBox(height: 8),
            ExpansionTile(
              key: const ValueKey('blueprint-tool-catalog'),
              tilePadding: EdgeInsets.zero,
              title: const Text('Tools'),
              subtitle: Text('${widget.configuredTools.length} configured'),
              children: [
                _configuredItems(
                  context,
                  widget.configuredTools,
                  widget.onRemoveTool,
                  label: 'Configured tools',
                ),
                _searchField(
                  key: 'blueprint-tool-search',
                  hint: 'Search tools by name, type or purpose',
                  query: _toolQuery,
                  controller: _toolSearchController,
                  onChanged: (value) => setState(() => _toolQuery = value),
                ),
                FutureBuilder<List<AgentToolCatalogItem>>(
                  future: widget.toolCatalog,
                  builder: (context, snapshot) {
                    if (snapshot.connectionState == ConnectionState.waiting) {
                      return const LinearProgressIndicator(minHeight: 2);
                    }
                    if (snapshot.hasError) {
                      return const Padding(
                        padding: EdgeInsets.all(8),
                        child: Text(
                          'Connector catalog unavailable. Existing tools are unchanged.',
                        ),
                      );
                    }
                    final entries = (snapshot.data ?? const [])
                        .where(
                          (entry) => _matches(_toolQuery, [
                            entry.label,
                            entry.type,
                            entry.category,
                            entry.source,
                            entry.description,
                          ]),
                        )
                        .toList();
                    if (entries.isEmpty) {
                      return Padding(
                        padding: const EdgeInsets.all(12),
                        child: Text(
                          _toolQuery.isEmpty
                              ? 'No connector types are currently published.'
                              : 'No tools match “$_toolQuery”. Try another search.',
                          textAlign: TextAlign.center,
                        ),
                      );
                    }
                    return Column(
                      crossAxisAlignment: CrossAxisAlignment.stretch,
                      children: [
                        Padding(
                          padding: const EdgeInsets.only(top: 4, bottom: 2),
                          child: Text(
                            '${entries.length} available',
                            style: Theme.of(context).textTheme.labelSmall,
                          ),
                        ),
                        for (final entry in entries) _toolCatalogItem(entry),
                      ],
                    );
                  },
                ),
              ],
            ),
            ExpansionTile(
              key: const ValueKey('blueprint-skill-catalog'),
              tilePadding: EdgeInsets.zero,
              title: const Text('Published skills'),
              subtitle: Text('${widget.configuredSkills.length} attached'),
              children: [
                _configuredItems(
                  context,
                  widget.configuredSkills,
                  widget.onRemoveSkill,
                  label: 'Attached skills',
                ),
                _searchField(
                  key: 'blueprint-skill-search',
                  hint: 'Search published skills',
                  query: _skillQuery,
                  controller: _skillSearchController,
                  onChanged: (value) => setState(() => _skillQuery = value),
                ),
                FutureBuilder<List<String>>(
                  future: widget.skillCatalog,
                  builder: (context, snapshot) {
                    if (snapshot.connectionState == ConnectionState.waiting) {
                      return const LinearProgressIndicator(minHeight: 2);
                    }
                    if (snapshot.hasError) {
                      return const Padding(
                        padding: EdgeInsets.all(8),
                        child: Text(
                          'Published skill catalog unavailable. Existing references are unchanged.',
                        ),
                      );
                    }
                    final selected = widget.configuredSkills
                        .map((node) => node.title)
                        .toSet();
                    final available =
                        (snapshot.data ?? const <String>[])
                            .where(
                              (id) =>
                                  !selected.contains(id) &&
                                  _matches(_skillQuery, [id]),
                            )
                            .toList()
                          ..sort();
                    if (available.isEmpty) {
                      return Padding(
                        padding: const EdgeInsets.all(12),
                        child: Text(
                          _skillQuery.isNotEmpty
                              ? 'No published skills match “$_skillQuery”.'
                              : selected.isEmpty
                              ? 'No published skills are currently available.'
                              : 'All available published skills are already attached.',
                          textAlign: TextAlign.center,
                        ),
                      );
                    }
                    return Column(
                      crossAxisAlignment: CrossAxisAlignment.stretch,
                      children: [
                        Padding(
                          padding: const EdgeInsets.only(top: 4, bottom: 2),
                          child: Text(
                            '${available.length} available',
                            style: Theme.of(context).textTheme.labelSmall,
                          ),
                        ),
                        for (final id in available) _skillCatalogItem(id),
                      ],
                    );
                  },
                ),
              ],
            ),
          ],
        ),
      ),
    );
  }

  Widget _configuredItems(
    BuildContext context,
    List<AgentNode> nodes,
    ValueChanged<int> onRemove, {
    required String label,
  }) {
    if (nodes.isEmpty) {
      return Padding(
        padding: const EdgeInsets.all(8),
        child: Align(
          alignment: Alignment.centerLeft,
          child: Text('No $label yet.'),
        ),
      );
    }
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        for (final node in nodes)
          ListTile(
            dense: true,
            contentPadding: EdgeInsets.zero,
            title: Text(node.title),
            subtitle: Text(
              node.description,
              maxLines: 2,
              overflow: TextOverflow.ellipsis,
            ),
            trailing: IconButton(
              tooltip: 'Remove ${node.title}',
              onPressed: node.sourceIndex == null
                  ? null
                  : () => onRemove(node.sourceIndex!),
              icon: const Icon(Icons.remove_circle_outline),
            ),
          ),
      ],
    );
  }
}
