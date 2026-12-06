import 'package:flutter_riverpod/legacy.dart';

/// Node ids to highlight for the run currently selected in Studio's execution
/// inspector. Kept separate from BPMN editor composition so the small shared
/// signal can be consumed without importing the legacy BPMN provider graph.
final runHighlightProvider = StateProvider<Set<String>>((ref) => const {});

/// The BPMN process currently open in the Studio editor.
final activeBpmnDiagramIdProvider = StateProvider<String?>((ref) => null);
