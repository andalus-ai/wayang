import 'dart:async';

import 'package:flutter_riverpod/legacy.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wy_bpmn_plugin/bpmn.dart';
import 'package:wy_bpmn_plugin/bpmn_repository.dart';
import 'package:wy_bpmn_plugin/provider/bpmn_provider.dart';
import 'package:wy_bpmn_plugin/provider/bpmn_repository_provider.dart';

class _ProcessLoadRepository implements BpmnRepositoryPort {
  final loads = <String, Completer<BpmnDiagram>>{};

  @override
  Future<BpmnDiagram> loadDiagram(String id) =>
      (loads[id] ??= Completer<BpmnDiagram>()).future;

  @override
  Future<BpmnDiagram> saveDiagram(BpmnDiagram diagram) async => diagram;

  @override
  Future<List<BpmnDiagnostic>> validateDiagram(BpmnDiagram diagram) async =>
      const [];

  @override
  Future<int> publishDiagram(String id) async => 1;

  @override
  Future<String> exportBpmn(String id) async => '';
}

void main() {
  test('late load from previous process cannot replace the active editor', () async {
    final repository = _ProcessLoadRepository();
    final container = ProviderContainer(
      overrides: [
        bpmnRepositoryPortProvider.overrideWithValue(repository),
      ],
    );
    addTearDown(container.dispose);

    container.read(activeBpmnDiagramIdProvider.notifier).state = 'process-a';
    expect(container.read(bpmnControllerProvider).loading, isTrue);

    // Switch while A's request is still pending. Riverpod disposes A's
    // controller and creates a separate controller for B.
    container.read(activeBpmnDiagramIdProvider.notifier).state = 'process-b';
    expect(container.read(bpmnControllerProvider).loading, isTrue);

    repository.loads['process-b']!.complete(
      const BpmnDiagram(id: 'process-b', name: 'Process B'),
    );
    await Future<void>.delayed(Duration.zero);

    expect(container.read(bpmnControllerProvider).diagram.id, 'process-b');
    expect(container.read(bpmnControllerProvider).diagram.name, 'Process B');

    // A completes last. Its disposed controller must not affect B's state.
    repository.loads['process-a']!.complete(
      const BpmnDiagram(id: 'process-a', name: 'Stale Process A'),
    );
    await Future<void>.delayed(Duration.zero);

    expect(container.read(bpmnControllerProvider).diagram.id, 'process-b');
    expect(container.read(bpmnControllerProvider).diagram.name, 'Process B');
  });
}
