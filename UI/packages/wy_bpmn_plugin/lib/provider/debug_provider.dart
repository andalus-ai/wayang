import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_riverpod/legacy.dart';

import '../bpmn_debug.dart';
import 'bpmn_debug_provider.dart';

/// Whether the debug dock under the BPMN canvas is open.
final bpmnDebugOpenProvider = StateProvider<bool>((ref) => false);

/// The run being inspected in the debug dock, scoped to its BPMN process.
final bpmnDebugRunIdProvider = StateProvider.family<String?, String>(
  (ref, processId) => null,
);

/// The mock-only test result shown in the dock, scoped to its BPMN process.
final bpmnTestRunProvider = StateProvider.family<BpmnTestRunResult?, String>(
  (ref, processId) => null,
);

/// Details for the selected persisted run.
final runDetailProvider = FutureProvider.autoDispose
    .family<BpmnRunSnapshot, String>((ref, runId) {
      return ref.watch(bpmnDebugPortProvider).getRun(runId);
    });

/// Live events for the selected persisted run.
final runEventsProvider = StreamProvider.autoDispose
    .family<List<BpmnRunEvent>, String>((ref, runId) async* {
      final events = <BpmnRunEvent>[];
      await for (final event
          in ref.watch(bpmnDebugPortProvider).watchRunEvents(runId)) {
        events.add(event);
        if (events.length > 200) events.removeRange(0, events.length - 200);
        yield List<BpmnRunEvent>.unmodifiable(events);
      }
    });

/// Recent runs of the open process.
final processRunsProvider = FutureProvider.autoDispose
    .family<List<BpmnRunSummary>, String>((ref, processId) {
      return ref
          .watch(bpmnDebugPortProvider)
          .listRuns(processId, limit: 20);
    });
