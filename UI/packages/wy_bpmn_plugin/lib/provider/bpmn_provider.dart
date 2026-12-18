import 'package:flutter_riverpod/legacy.dart';

import '../bpmn.dart';
import '../models/bpmn_clip.dart';
import '../models/editor_state.dart';
import 'bpmn_controller.dart';
import 'bpmn_repository_provider.dart';
import 'run_highlight_provider.dart';

export '../models/bpmn_clip.dart';
export 'run_highlight_provider.dart';

/// Grid size in canvas pixels, used by snap-to-grid and arrow-key nudging.
const double bpmnGrid = 20;

/// Whether dragging snaps nodes to the grid.
final bpmnSnapProvider = StateProvider<bool>((ref) => false);

/// Nodes and internal flows copied from a diagram, retained in memory only.
final bpmnClipboardProvider = StateProvider<BpmnClip?>((ref) => null);

/// Editor state for the active process. Persistence is supplied by the host.
final bpmnControllerProvider =
    StateNotifierProvider<BpmnController, BpmnEditorState>((ref) {
  final processId = ref.watch(activeBpmnDiagramIdProvider) ?? '';
  final controller = BpmnController(
    ref.watch(bpmnRepositoryPortProvider),
    processId,
  );

  // The editor controller owns the canvas presentation state. Studio's run
  // inspector publishes a process-scoped signal here; bridge it into the
  // controller only when the signal belongs to the active process.
  void syncRunHighlight() {
    final highlight = ref.read(runHighlightProcessIdProvider) == processId
        ? ref.read(runHighlightProvider)
        : const <String>{};
    controller.setHighlight(highlight);
  }

  syncRunHighlight();
  ref.listen(runHighlightProvider, (_, _) => syncRunHighlight());
  ref.listen(runHighlightProcessIdProvider, (_, _) => syncRunHighlight());
  return controller;
});
