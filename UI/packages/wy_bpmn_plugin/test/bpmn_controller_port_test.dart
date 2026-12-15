import 'package:flutter_test/flutter_test.dart';
import 'package:wy_bpmn_plugin/bpmn.dart';
import 'package:wy_bpmn_plugin/bpmn_repository.dart';
import 'package:wy_bpmn_plugin/provider/bpmn_controller.dart';

class _FakeBpmnRepository implements BpmnRepositoryPort {
  int loads = 0;
  int saves = 0;
  int validations = 0;
  int publishes = 0;
  int exports = 0;

  @override
  Future<BpmnDiagram> loadDiagram(String id) async {
    loads++;
    return BpmnDiagram(id: id);
  }

  @override
  Future<BpmnDiagram> saveDiagram(BpmnDiagram diagram) async {
    saves++;
    return diagram.copyWith(revision: 2);
  }

  @override
  Future<List<BpmnDiagnostic>> validateDiagram(BpmnDiagram diagram) async {
    validations++;
    return const [
      BpmnDiagnostic(
        severity: DiagnosticLevel.warning,
        message: 'Review the process path.',
      ),
    ];
  }

  @override
  Future<int> publishDiagram(String id) async {
    publishes++;
    return 3;
  }

  @override
  Future<String> exportBpmn(String id) async {
    exports++;
    return '<definitions />';
  }
}

void main() {
  test('controller uses only the repository port for persistence actions', () async {
    final repository = _FakeBpmnRepository();
    final controller = BpmnController(repository, '');

    await controller.validate();
    expect(controller.state.diagnostics, hasLength(1));
    expect(controller.state.diagnostics.single.message, 'Review the process path.');

    expect(await controller.save(), isTrue);
    expect(controller.state.diagram.revision, 2);
    expect(controller.state.dirty, isFalse);

    await controller.publish();
    expect(controller.state.publishedVersion, 3);
    expect(repository.saves, 2);
    expect(repository.validations, 1);
    expect(repository.publishes, 1);

    expect(await controller.exportXml(), '<definitions />');
    expect(repository.exports, 1);
    controller.dispose();
  });

  test('accepts a persisted lifecycle result without discarding undo history', () {
    final controller = BpmnController(_FakeBpmnRepository(), '');
    controller.addLane();
    final renamed = controller.state.diagram.copyWith(name: 'Renamed', revision: 4);

    controller.acceptSavedDiagram(renamed);
    expect(controller.state.diagram.name, 'Renamed');
    expect(controller.state.diagram.revision, 4);
    expect(controller.state.dirty, isFalse);
    expect(controller.state.canUndo, isTrue);

    controller.undo();
    expect(controller.state.dirty, isTrue);
    controller.dispose();
  });

  test('controller loads a diagram through the port', () async {
    final repository = _FakeBpmnRepository();
    final controller = BpmnController(repository, 'orders');
    await Future<void>.delayed(Duration.zero);
    expect(repository.loads, 1);
    expect(controller.state.diagram.id, 'orders');
    controller.dispose();
  });
}
