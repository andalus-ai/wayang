import 'package:flutter_riverpod/legacy.dart';

import '../bpmn_debug.dart';
import 'bpmn_debug_provider.dart';

/// Whether the debug dock under the BPMN canvas is open.
final bpmnDebugOpenProvider = StateProvider<bool>((ref) => false);

/// The run being inspected in the debug dock, or null.
final bpmnDebugRunIdProvider = StateProvider<String?>((ref) => null);

/// The result of a test run (mocks only, never stored) shown in the dock instead of a real run, or null.
final bpmnTestRunProvider = StateProvider<BpmnTestRunResult?>((ref) => null);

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
