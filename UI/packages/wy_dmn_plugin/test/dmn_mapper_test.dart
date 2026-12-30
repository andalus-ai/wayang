import 'package:flutter_test/flutter_test.dart';
import 'package:wy_dmn_plugin/dmn.dart';
import 'package:wy_dmn_plugin/dmn/dmn_mapper.dart';

void main() {
  group('DMN document mapper', () {
    test('round-trips decision table metadata and rules', () {
      const table = DmnDecisionTable(
        id: 'decision-risk',
        name: 'Risk assessment',
        hitPolicy: DmnHitPolicy.first,
        projectId: 'project-1',
        inputs: [
          DmnColumn(
            id: 'age',
            label: 'Applicant age',
            expression: 'applicant.age',
            type: DmnType.number,
          ),
        ],
        outputs: [
          DmnColumn(
            id: 'risk',
            label: 'Risk class',
            type: DmnType.string,
          ),
        ],
        rules: [
          DmnRule(
            id: 'adult',
            inputEntries: ['>=18'],
            outputEntries: ['"standard"'],
            annotation: 'Adult applicants',
          ),
        ],
      );

      final document = dmnToDocument(table);
      final restored = dmnFromDocument(document, revision: 7);

      expect(restored.id, table.id);
      expect(restored.name, table.name);
      expect(restored.projectId, table.projectId);
      expect(restored.revision, 7);
      expect(restored.hitPolicy, DmnHitPolicy.first);
      expect(restored.inputs.single.label, 'Applicant age');
      expect(restored.inputs.single.expression, 'applicant.age');
      expect(restored.inputs.single.type, DmnType.number);
      expect(restored.outputs.single.label, 'Risk class');
      expect(restored.rules.single.id, 'adult');
      expect(restored.rules.single.inputEntries, ['>=18']);
      expect(restored.rules.single.outputEntries, ['"standard"']);
      expect(restored.rules.single.annotation, 'Adult applicants');
    });

    test('rejects documents that are not a single decision table', () {
      expect(
        () => dmnFromDocument({'id': 'empty', 'decisions': const []}),
        throwsA(isA<DmnDocumentFormatException>()),
      );
    });

    test('tolerates non-map and non-list optional metadata', () {
      final restored = dmnFromDocument({
        'id': 'minimal',
        'decisions': [
          {
            'name': 'result',
            'type': 'table',
            'hitPolicy': 'UNIQUE',
            'inputs': const [],
            'outputs': const [],
            'rules': const [],
          },
        ],
        'studio': 'legacy-metadata',
      });

      expect(restored.id, 'minimal');
      expect(restored.inputs, isEmpty);
      expect(restored.outputs, isEmpty);
      expect(restored.rules, isEmpty);
    });
  });
}
