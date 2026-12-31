import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:wy_core/wy_core.dart';
import 'package:wy_schema/wy_schema.dart';

/// Minimal agent entry needed by the BPMN inspector's agent dropdown.
class BpmnAgentChoice {
  const BpmnAgentChoice({required this.id, required this.label});
  final String id;
  final String label;
}

/// Minimal runtime component entry needed by the BPMN inspector.
class BpmnComponentCatalogEntry {
  const BpmnComponentCatalogEntry({
    required this.id,
    required this.version,
    required this.kind,
    required this.displayName,
    this.uiHints = const {},
  });

  final String id;
  final String version;
  final String kind;
  final String displayName;
  final Map<String, dynamic> uiHints;
}

enum InputState { connected, mapped, empty }

class ComponentInput {
  const ComponentInput({
    required this.name,
    required this.type,
    required this.mandatory,
    required this.description,
  });

  final String name;
  final String type;
  final bool mandatory;
  final String description;
}

List<ComponentInput> componentInputs(BpmnComponentCatalogEntry entry) {
  final out = <ComponentInput>[];
  for (final raw in asList(entry.uiHints['inputs'])) {
    final m = asMap(raw);
    final name = m['name'];
    if (name is! String || name.isEmpty) continue;
    out.add(
      ComponentInput(
        name: name,
        type: (m['type'] as String?) ?? 'any',
        mandatory: m['mandatory'] == true,
        description: (m['description'] as String?) ?? '',
      ),
    );
  }
  return [...out.where((i) => i.mandatory), ...out.where((i) => !i.mandatory)];
}

BpmnComponentCatalogEntry? componentForNode(
  List<BpmnComponentCatalogEntry> components,
  Map<String, dynamic> props,
) {
  final bound = props['wayang.component.id'];
  if (bound is String && bound.isNotEmpty) {
    for (final c in components) {
      if (c.id == bound) return c;
    }
  }
  final connector = props['connector'];
  if (connector is String && connector.isNotEmpty) {
    for (final c in components) {
      if (c.kind == 'CONNECTOR' && c.id.endsWith('.$connector')) return c;
    }
  }
  return null;
}

InputState inputState(ComponentInput input, Map<String, dynamic> props) {
  final direct = asMap(props['inputs'])[input.name];
  if (direct != null && '$direct'.trim().isNotEmpty) {
    return InputState.connected;
  }
  final mapping = props['inputMapping'];
  if (mapping is Map && mapping.isNotEmpty) return InputState.mapped;
  if (mapping is String && mapping.trim().isNotEmpty) return InputState.mapped;
  return InputState.empty;
}

List<ComponentInput> unsuppliedMandatory(
  List<ComponentInput> inputs,
  Map<String, dynamic> props,
) => [
  for (final i in inputs)
    if (i.mandatory && inputState(i, props) == InputState.empty) i,
];

typedef BpmnMappingFieldFactory =
    FieldBuilder Function({
      required bool output,
      required String nodeId,
      required Map<String, dynamic> props,
      bool decisionInputs,
    });

/// Host-injected node catalog provider for the BPMN palette and inspector.
final nodeCatalogProvider = FutureProvider<List<NodeCatalogEntry>>(
  (ref) async => const [],
);

/// Host-injected runtime component catalog provider for the BPMN inspector.
final componentCatalogProvider =
    FutureProvider<List<BpmnComponentCatalogEntry>>((ref) async => const []);

/// Host-injected agent choices provider for the BPMN agent-task picker.
final agentChoicesProvider = FutureProvider.autoDispose<List<BpmnAgentChoice>>(
  (ref) async => const [],
);

/// Host-injected definitions catalog provider for BPMN definition pickers.
final definitionsProvider = FutureProvider.autoDispose
    .family<List<DefinitionSummary>, DefinitionKind>(
      (ref, kind) async => const [],
    );

/// Host-injected field mapping editor factory; falls back to an empty box
/// when hosted without a mapping builder.
final mappingFieldBuilderProvider = Provider<BpmnMappingFieldFactory>(
  (ref) => ({
    required bool output,
    required String nodeId,
    required Map<String, dynamic> props,
    bool decisionInputs = false,
  }) => (context, value, onChanged) => const SizedBox.shrink(),
);
