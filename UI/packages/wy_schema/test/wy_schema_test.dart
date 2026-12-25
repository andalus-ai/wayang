import 'package:flutter_test/flutter_test.dart';
import 'package:wy_schema/wy_schema.dart';

void main() {
  test('public barrel exposes shared definition contracts', () {
    expect(DefinitionKind.process.path, 'process');
    expect(DefinitionKind.agent.label, 'Agents');

    final project = Project.fromJson({'id': 'p-1', 'name': 'Operations'});
    expect(project.name, 'Operations');

    final summary = DefinitionSummary.fromJson(DefinitionKind.process, {
      'id': 'order-flow',
      'hasDraft': true,
      'latestVersion': 2,
    });
    expect(summary.isPublished, isTrue);
    expect(summary.hasDraft, isTrue);

    final stored = StoredDefinition.fromJson({
      'kind': 'process',
      'id': 'order-flow',
      'version': 0,
      'revision': 3,
      'document': {'id': 'order-flow'},
    });
    expect(stored.isDraft, isTrue);
    expect(stored.revision, 3);

    final report = ValidationReport.fromJson({
      'valid': false,
      'items': [{'severity': 'ERROR', 'message': 'Missing start event'}],
    });
    expect(report.valid, isFalse);
    expect(report.items.single.isError, isTrue);
  });

  test('JSON copy helper deep-copies nested JSON without aliasing', () {
    final original = <String, dynamic>{
      'name': 'workflow',
      'steps': [
        {'type': 'http', 'headers': {'x-trace': 'abc'}},
      ],
    };

    final copy = deepCopyJson(original) as Map<String, dynamic>;
    (copy['steps'] as List).add({'type': 'transform'});
    (((copy['steps'] as List).first as Map)['headers'] as Map)['x-trace'] = 'changed';

    expect((original['steps'] as List), hasLength(1));
    expect(
      (((original['steps'] as List).first as Map)['headers'] as Map)['x-trace'],
      'abc',
    );
  });

  test('shared node test policy stays available without Studio imports', () {
    expect(canTestNode({'connector': 'http', 'method': 'GET'}), isTrue);
    expect(canTestNode({'connector': 'http', 'method': 'POST'}), isFalse);
  });
}
