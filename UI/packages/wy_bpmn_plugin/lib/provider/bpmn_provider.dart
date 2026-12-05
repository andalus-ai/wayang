import 'dart:async';

import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../../wds_bpmn/lib/bpmn/core/utils.dart';
import '../../../wds_bpmn/lib/bpmn/data/api_client.dart';
import '../../../wds_bpmn/lib/bpmn/data/bpmn_mapper.dart';
import '../../../wds_bpmn/lib/bpmn/data/wayang_repository.dart';
import '../../../wds_bpmn/lib/bpmn/features/bpmn/auto_layout.dart';
import '../../../wds_bpmn/lib/bpmn/features/bpmn/selection.dart';
import '../../../wds_bpmn/lib/bpmn/models/bpmn.dart';
import '../../../wds_bpmn/lib/bpmn/models/wayang.dart';
import '../../../wds_bpmn/lib/bpmn/provider/app_providers.dart';

/// Nodes to mark on the canvas (set by the Runs screen to show the path a run took).
final runHighlightProvider = StateProvider<Set<String>>((ref) => const {});

/// The process open in the designer (null until one is picked or created).
final activeBpmnDiagramIdProvider = StateProvider<String?>((ref) => null);

/// Grid size in canvas pixels, used by snap-to-grid and by arrow-key nudging.
const double bpmnGrid = 20;

/// Whether dragging snaps nodes to the grid.
final bpmnSnapProvider = StateProvider<bool>((ref) => false);

/// Nodes (with the flows that run between them) copied from a diagram, ready to paste into this or another process. Kept in memory
/// only: it is not written to the system clipboard and is gone when Studio closes.
class BpmnClip {
  const BpmnClip(this.nodes, this.flows);

  final List<BpmnNode> nodes;
  final List<BpmnFlow> flows;

  bool get isEmpty => nodes.isEmpty;
}

/// What Ctrl+C / Ctrl+X last copied. Survives switching processes, which is what makes copying between processes work.
final bpmnClipboardProvider = StateProvider<BpmnClip?>((ref) => null);

/// The editor for the process picked in [activeBpmnDiagramIdProvider] (an empty id = nothing open).
final bpmnControllerProvider =
    StateNotifierProvider<BpmnController, BpmnEditorState>((ref) {
      return BpmnController(
        ref.watch(repositoryProvider),
        ref.watch(activeBpmnDiagramIdProvider) ?? '',
      );
    });

/// Summaries of the process definitions (id + name); a process is loaded in full when opened.
final bpmnDiagramListProvider =
    FutureProvider.autoDispose<List<DefinitionSummary>>((ref) {
      return ref.watch(definitionsProvider(DefinitionKind.process).future);
    });

/// New/duplicate/rename/delete for the process picker — a list-level concern, separate from [BpmnController]
/// which only edits one diagram.
class BpmnDiagramActions {
  BpmnDiagramActions(this.ref);
  final Ref ref;

  Future<void> createNew(String name) async {
    final repo = ref.read(repositoryProvider);
    final id = IdGen.next('process');
    final diagram = BpmnDiagram(
      id: id,
      name: name,
      projectId: ref.read(activeProjectIdProvider),
      lanes: const [BpmnLane(id: 'lane-1', name: 'Participant', order: 0)],
    );
    await repo.saveDiagram(diagram);
    ref.invalidate(bpmnDiagramListProvider);
    ref.read(activeBpmnDiagramIdProvider.notifier).state = id;
  }

  Future<void> duplicate(BpmnDiagram source) async {
    final repo = ref.read(repositoryProvider);
    final id = IdGen.next('process');
    final clone = BpmnDiagram(
      id: id,
      name: '${source.name} (copy)',
      lanes: source.lanes,
      nodes: source.nodes,
      flows: source.flows,
      projectId: source.projectId,
    );
    await repo.saveDiagram(clone);
    ref.invalidate(bpmnDiagramListProvider);
    ref.read(activeBpmnDiagramIdProvider.notifier).state = id;
  }

  Future<void> rename(BpmnDiagram diagram, String newName) async {
    await ref
        .read(repositoryProvider)
        .saveDiagram(diagram.copyWith(name: newName));
    ref.invalidate(bpmnDiagramListProvider);
  }

  /// Deletes the *draft*; published versions are immutable and stay (runs may reference them).
  Future<void> deleteDraft(String id, List<DefinitionSummary> remaining) async {
    await ref.read(repositoryProvider).deleteDraft(DefinitionKind.process, id);
    ref.invalidate(bpmnDiagramListProvider);
    final others = remaining.where((d) => d.id != id).toList();
    ref.read(activeBpmnDiagramIdProvider.notifier).state = others.isNotEmpty
        ? others.first.id
        : null;
  }

  /// Turns BPMN 2.0 XML into a new draft (the server's importer adds a layout when the XML has none).
  Future<String> importXml(String xml) async {
    final repo = ref.read(repositoryProvider);
    final doc = await repo.importBpmn(xml);
    final id = IdGen.next('process');
    final imported = bpmnFromDocument({...doc, 'id': id});
    await repo.saveDiagram(imported);
    ref.invalidate(bpmnDiagramListProvider);
    ref.read(activeBpmnDiagramIdProvider.notifier).state = id;
    return id;
  }
}

final bpmnDiagramActionsProvider = Provider((ref) => BpmnDiagramActions(ref));
