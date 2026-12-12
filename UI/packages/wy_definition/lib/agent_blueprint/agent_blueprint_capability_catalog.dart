import 'package:flutter/material.dart';

import 'agent_blueprint_catalog_model.dart';
import 'agent_blueprint_model.dart';

/// Catalog and configured-reference controls for the Agent Blueprint.
///
/// The widget owns no repository/provider access and never edits the document.
/// All mutations are delegated to the definition editor's shared draft session.
class AgentBlueprintCapabilityCatalog extends StatelessWidget {
  const AgentBlueprintCapabilityCatalog({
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

  final Future<List<AgentBlueprintToolCatalogItem>> toolCatalog;
  final Future<List<String>> skillCatalog;
  final List<AgentBlueprintNode> configuredTools;
  final List<AgentBlueprintNode> configuredSkills;
  final ValueChanged<String> onAddTool;
  final ValueChanged<int> onRemoveTool;
  final ValueChanged<String> onAddSkill;
  final ValueChanged<int> onRemoveSkill;

  @override
  Widget build(BuildContext context) {
    return Card(
      margin: EdgeInsets.zero,
      child: Padding(
        padding: const EdgeInsets.all(12),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Text('Capability catalog', style: Theme.of(context).textTheme.titleSmall),
            const SizedBox(height: 4),
            Text(
              'Add tool types and published skills to this agent. A reference does not install a plugin, connect a service, provide credentials or grant permission.',
              style: Theme.of(context).textTheme.bodySmall,
            ),
            const SizedBox(height: 8),
            ExpansionTile(
              key: const ValueKey('blueprint-tool-catalog'),
              tilePadding: EdgeInsets.zero,
              title: const Text('Tools'),
              subtitle: Text('${configuredTools.length} configured'),
              children: [
                _configuredItems(
                  context,
                  configuredTools,
                  onRemoveTool,
                  label: 'Configured tools',
                ),
                FutureBuilder<List<AgentBlueprintToolCatalogItem>>(
                  future: toolCatalog,
                  builder: (context, snapshot) {
                    if (snapshot.connectionState == ConnectionState.waiting) {
                      return const LinearProgressIndicator(minHeight: 2);
                    }
                    if (snapshot.hasError) {
                      return const Padding(
                        padding: EdgeInsets.all(8),
                        child: Text('Connector catalog unavailable. Existing tools are unchanged.'),
                      );
                    }
                    final entries = snapshot.data ?? const [];
                    if (entries.isEmpty) {
                      return const Padding(
                        padding: EdgeInsets.all(8),
                        child: Text('No connector types are currently published.'),
                      );
                    }
                    return Column(
                      crossAxisAlignment: CrossAxisAlignment.stretch,
                      children: [
                        for (final entry in entries)
                          ListTile(
                            dense: true,
                            contentPadding: EdgeInsets.zero,
                            title: Text(entry.label),
                            subtitle: Text([
                              entry.category,
                              entry.type,
                              if (entry.source.isNotEmpty) entry.source,
                              if (entry.description.isNotEmpty) entry.description,
                            ].join(' · '), maxLines: 2, overflow: TextOverflow.ellipsis),
                            trailing: IconButton(
                              key: ValueKey('blueprint-add-tool-${entry.type}'),
                              tooltip: 'Add ${entry.label}',
                              onPressed: () => onAddTool(entry.type),
                              icon: const Icon(Icons.add_circle_outline),
                            ),
                          ),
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
              subtitle: Text('${configuredSkills.length} attached'),
              children: [
                _configuredItems(
                  context,
                  configuredSkills,
                  onRemoveSkill,
                  label: 'Attached skills',
                ),
                FutureBuilder<List<String>>(
                  future: skillCatalog,
                  builder: (context, snapshot) {
                    if (snapshot.connectionState == ConnectionState.waiting) {
                      return const LinearProgressIndicator(minHeight: 2);
                    }
                    if (snapshot.hasError) {
                      return const Padding(
                        padding: EdgeInsets.all(8),
                        child: Text('Published skill catalog unavailable. Existing references are unchanged.'),
                      );
                    }
                    final selected = configuredSkills.map((node) => node.title).toSet();
                    final available = (snapshot.data ?? const <String>[])
                        .where((id) => !selected.contains(id)).toList()..sort();
                    if (available.isEmpty) {
                      return Padding(
                        padding: const EdgeInsets.all(8),
                        child: Text(selected.isEmpty
                            ? 'No published skills are currently available.'
                            : 'All available published skills are already attached.'),
                      );
                    }
                    return Column(
                      children: [
                        for (final id in available)
                          ListTile(
                            dense: true,
                            contentPadding: EdgeInsets.zero,
                            title: Text(id),
                            trailing: IconButton(
                              key: ValueKey('blueprint-add-skill-$id'),
                              tooltip: 'Attach $id',
                              onPressed: () => onAddSkill(id),
                              icon: const Icon(Icons.add_circle_outline),
                            ),
                          ),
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
    List<AgentBlueprintNode> nodes,
    ValueChanged<int> onRemove,
    {required String label}
  ) {
    if (nodes.isEmpty) {
      return Padding(
        padding: const EdgeInsets.all(8),
        child: Align(alignment: Alignment.centerLeft, child: Text('No $label yet.')),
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
            subtitle: Text(node.description, maxLines: 2, overflow: TextOverflow.ellipsis),
            trailing: IconButton(
              tooltip: 'Remove ${node.title}',
              onPressed: node.sourceIndex == null ? null : () => onRemove(node.sourceIndex!),
              icon: const Icon(Icons.remove_circle_outline),
            ),
          ),
      ],
    );
  }
}
