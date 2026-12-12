import 'dart:convert';

import 'package:flutter/material.dart';

import 'agent_blueprint_model.dart';
import 'agent_blueprint_rag_search_config.dart';

typedef AgentBlueprintToolConfigChanged = void Function(
  int sourceIndex,
  Map<String, dynamic> config,
);

/// Guided editor for the rag-search contract already exposed by Basic mode.
/// Unknown config and retrieval keys are preserved on every field update.
class AgentBlueprintRagSearchInspector extends StatelessWidget {
  const AgentBlueprintRagSearchInspector({
    super.key,
    required this.node,
    required this.onChanged,
  });

  final AgentBlueprintNode node;
  final AgentBlueprintToolConfigChanged onChanged;

  Map<String, dynamic> _retrieval() {
    final value = node.toolConfig['retrieval'];
    return value is Map ? Map<String, dynamic>.from(value) : <String, dynamic>{};
  }

  void _update(Map<String, dynamic> config) {
    final index = node.sourceIndex;
    if (index != null) onChanged(index, config);
  }

  @override
  Widget build(BuildContext context) {
    final retrieval = _retrieval();
    final rawMethod = retrieval['method'] is String
        ? retrieval['method'] as String
        : 'bm25';
    final methods = const ['bm25', 'vector', 'hybrid'];
    final selectedMethod = methods.contains(rawMethod) ? rawMethod : rawMethod;
    final rawTopK = retrieval['topK'];
    final topKText = rawTopK?.toString() ?? '5';
    final knowledge = node.toolConfig['knowledge'] is String
        ? node.toolConfig['knowledge'] as String
        : '';

    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Text('Knowledge retrieval',
            style: Theme.of(context).textTheme.titleSmall),
        const SizedBox(height: 4),
        Text(
          'Searches documents already ingested into the selected knowledge base. It does not upload or ingest files.',
          style: Theme.of(context).textTheme.bodySmall,
        ),
        const SizedBox(height: 10),
        TextFormField(
          key: ValueKey('blueprint-rag-knowledge-${node.id}-${knowledge}'),
          initialValue: knowledge,
          decoration: const InputDecoration(
            labelText: 'Knowledge base name',
            isDense: true,
            border: OutlineInputBorder(),
          ),
          onFieldSubmitted: (value) =>
              _update(withRagSearchKnowledge(node.toolConfig, value)),
        ),
        const SizedBox(height: 8),
        DropdownButtonFormField<String>(
          key: ValueKey('blueprint-rag-method-${node.id}-${rawMethod}'),
          value: selectedMethod,
          isExpanded: true,
          decoration: const InputDecoration(
            labelText: 'Retrieval method',
            isDense: true,
            border: OutlineInputBorder(),
          ),
          items: [
            const DropdownMenuItem(
              value: 'bm25',
              child: Text('BM25 · keyword search'),
            ),
            const DropdownMenuItem(
              value: 'vector',
              child: Text('Vector · semantic search'),
            ),
            const DropdownMenuItem(
              value: 'hybrid',
              child: Text('Hybrid · keyword + semantic'),
            ),
            if (!methods.contains(rawMethod))
              DropdownMenuItem(
                value: rawMethod,
                child: Text('Unrecognized current value · $rawMethod'),
              ),
          ],
          onChanged: (value) {
            if (value != null) {
              _update(withRagSearchMethod(node.toolConfig, value));
            }
          },
        ),
        const SizedBox(height: 8),
        TextFormField(
          key: ValueKey('blueprint-rag-topk-${node.id}-${topKText}'),
          initialValue: topKText,
          keyboardType: TextInputType.number,
          decoration: const InputDecoration(
            labelText: 'Maximum passages (1–50)',
            isDense: true,
            border: OutlineInputBorder(),
          ),
          onFieldSubmitted: (value) {
            final parsed = int.tryParse(value.trim());
            if (parsed == null || parsed < 1 || parsed > 50) {
              ScaffoldMessenger.of(context).showSnackBar(
                const SnackBar(content: Text('Enter a whole number from 1 to 50.')),
              );
              return;
            }
            _update(withRagSearchTopK(node.toolConfig, parsed));
          },
        ),
        const SizedBox(height: 6),
        Text(
          'Vector and hybrid retrieval require an embedder configured when documents are ingested. The server validates the knowledge base at run time.',
          style: Theme.of(context).textTheme.bodySmall,
        ),
      ],
    );
  }
}
