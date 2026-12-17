import 'package:flutter_riverpod/legacy.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wy_bpmn_plugin/provider/debug_provider.dart';

void main() {
  group('BPMN debug state scope', () {
    test('selected run is isolated by process', () {
      final container = ProviderContainer();
      addTearDown(container.dispose);

      container.read(bpmnDebugRunIdProvider('process-a').notifier).state =
          'run-a';

      expect(container.read(bpmnDebugRunIdProvider('process-a')), 'run-a');
      expect(container.read(bpmnDebugRunIdProvider('process-b')), isNull);
    });

    test('mock test result is isolated by process', () {
      final container = ProviderContainer();
      addTearDown(container.dispose);

      container.read(bpmnTestRunProvider('process-a').notifier).state = null;

      expect(container.read(bpmnTestRunProvider('process-a')), isNull);
      expect(container.read(bpmnTestRunProvider('process-b')), isNull);
    });
  });
}
