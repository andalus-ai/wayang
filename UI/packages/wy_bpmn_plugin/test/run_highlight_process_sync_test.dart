import 'package:flutter_riverpod/legacy.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wy_bpmn_plugin/bpmn.dart';
import 'package:wy_bpmn_plugin/bpmn_repository.dart';
import 'package:wy_bpmn_plugin/provider/bpmn_provider.dart';
import 'package:wy_bpmn_plugin/provider/bpmn_repository_provider.dart';

class _FakeBpmnRepository implements BpmnRepositoryPort {
  @override
  Future<BpmnDiagram> loadDiagram(String id) async => BpmnDiagram(id: id);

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
  test('external run highlights apply only to their owning process', () {
    final container = ProviderContainer(
      overrides: [
        bpmnRepositoryPortProvider.overrideWithValue(_FakeBpmnRepository()),
      ],
    );
    addTearDown(container.dispose);

    container.read(activeBpmnDiagramIdProvider.notifier).state = 'process-a';
    container.read(runHighlightProcessIdProvider.notifier).state =
        'process-a';
    container.read(runHighlightProvider.notifier).state = {'node-a'};

    expect(
      container.read(bpmnControllerProvider).highlight,
      {'node-a'},
    );

    container.read(runHighlightProcessIdProvider.notifier).state =
        'process-b';

    expect(container.read(bpmnControllerProvider).highlight, isEmpty);

    container.read(runHighlightProcessIdProvider.notifier).state =
        'process-a';

    expect(
      container.read(bpmnControllerProvider).highlight,
      {'node-a'},
    );
  });
}
