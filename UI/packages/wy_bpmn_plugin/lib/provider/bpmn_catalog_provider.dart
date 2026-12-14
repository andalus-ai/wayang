import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../bpmn_catalog.dart';

/// The host supplies the process catalog capability.
final bpmnCatalogPortProvider = Provider<BpmnCatalogPort>(
  (ref) => throw StateError(
    'BpmnCatalogPort must be supplied by the host application.',
  ),
);

/// The process summaries displayed by the BPMN editor's process picker.
final bpmnProcessesProvider = FutureProvider<List<BpmnProcessSummary>>(
  (ref) => ref.watch(bpmnCatalogPortProvider).listProcesses(),
);
