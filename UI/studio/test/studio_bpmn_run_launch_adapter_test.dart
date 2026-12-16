import 'package:flutter_test/flutter_test.dart';
import 'package:wy_bpmn_plugin/bpmn_run_launch.dart';

import '../lib/features/studio/studio_bpmn_run_launch_adapter.dart';

void main() {
  group('StudioBpmnRunLaunchAdapter', () {
    test('exposes host execution availability', () {
      const adapter = StudioBpmnRunLaunchAdapter(
        canStartRun: true,
        onRequestStartRun: _ignoreProcess,
      );

      expect(adapter.canStartRun, isTrue);
    });

    test('delegates process launch to the host callback', () {
      String? requestedProcessId;
      final adapter = StudioBpmnRunLaunchAdapter(
        canStartRun: false,
        onRequestStartRun: (processId) => requestedProcessId = processId,
      );

      adapter.requestStartRun('process-123');

      expect(requestedProcessId, 'process-123');
    });
  });
}

void _ignoreProcess(String processId) {}
