import 'package:flutter_riverpod/legacy.dart';

import '../bpmn_debug.dart';

/// Whether the debug dock under the BPMN canvas is open.
final bpmnDebugOpenProvider = StateProvider<bool>((ref) => false);

/// The run being inspected in the debug dock, or null.
final bpmnDebugRunIdProvider = StateProvider<String?>((ref) => null);

/// The result of a test run (mocks only, never stored) shown in the dock instead of a real run, or null.
final bpmnTestRunProvider = StateProvider<BpmnTestRunResult?>((ref) => null);

/// Recent runs of the open process.
final processRunsProvider = FutureProvider.autoDispose
    .family<List<RunView>, String>((ref, processId) {
      return ref
          .watch(repositoryProvider)
          .listRuns(processId: processId, limit: 20);
    });
