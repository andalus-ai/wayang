import 'package:flutter_riverpod/legacy.dart';

import '../bpmn.dart';
import '../models/bpmn_clip.dart';
import '../models/editor_state.dart';
import 'bpmn_controller.dart';
import 'bpmn_repository_provider.dart';

export '../models/bpmn_clip.dart';

/// Nodes to mark on the canvas (set by the Runs feature).
final runHighlightProvider = StateProvider<Set<String>>((ref) => const {});

/// The process open in the designer (null until one is picked or created).
final activeBpmnDiagramIdProvider = StateProvider<String?>((ref) => null);

/// Grid size in canvas pixels, used by snap-to-grid and arrow-key nudging.
const double bpmnGrid = 20;

/// Whether dragging snaps nodes to the grid.
final bpmnSnapProvider = StateProvider<bool>((ref) => false);

/// Nodes and internal flows copied from a diagram, retained in memory only.
final bpmnClipboardProvider = StateProvider<BpmnClip?>((ref) => null);

/// Editor state for the active process. Persistence is supplied by the host.
final bpmnControllerProvider =
    StateNotifierProvider<BpmnController, BpmnEditorState>((ref) {
  return BpmnController(
    ref.watch(bpmnRepositoryPortProvider),
    ref.watch(activeBpmnDiagramIdProvider) ?? '',
  );
});
