import 'package:wy_bpmn_plugin/bpmn.dart';
import 'package:wy_bpmn_plugin/bpmn_repository.dart';

class FakeBpmnRepository implements BpmnRepositoryPort {
  @override
  Future<BpmnDiagram> loadDiagram(String id) async => BpmnDiagram(id: id);

  @override
  Future<BpmnDiagram> saveDiagram(BpmnDiagram diagram) async => diagram;

  @override
  Future<List<BpmnDiagnostic>> validateDiagram(BpmnDiagram diagram) async => const [];

  @override
  Future<int> publishDiagram(String id) async => 1;

  @override
  Future<String> exportBpmn(String id) async => '<definitions />';
}
