import 'package:flutter_test/flutter_test.dart';
import 'package:wayang_studio/features/runs/test_run.dart';

void main() {
  final json = {
    'mode': 'dry-run',
    'processId': 'orders',
    'status': 'WAITING',
    'steps': [
      {'nodeId': 's', 'outcome': 'COMPLETED', 'outputs': {}},
      {
        'nodeId': 'rule',
        'outcome': 'COMPLETED',
        'outputs': {'level': 'high'}
      },
      {
        'nodeId': 'cheap',
        'outcome': 'SKIPPED',
        'outputs': {'active': false}
      },
      {'nodeId': 'approve', 'outcome': 'WAITING', 'outputs': {}},
      {
        'nodeId': 'approve',
        'outcome': 'COMPLETED',
        'outputs': {'approved': true}
      },
    ],
    'stepsTruncated': false,
    'variables': {'amount': 5000, 'rule.level': 'high'},
    'calls': [
      {
        'kind': 'connector',
        'name': 'slack',
        'config': {'botToken': '<secret:SLACK>'},
        'inputs': {'text': 'hi'}
      },
    ],
    'callsTruncated': false,
    'mockedConnectors': ['slack'],
    'mockedAgents': [],
    'waiting': [],
    'notes': ['Ran the drafts of this project.'],
  };

  test('a result is read from the server JSON', () {
    final r = TestRunResult.fromJson(json);
    expect(r.processId, 'orders');
    expect(r.status, 'WAITING');
    expect(r.steps.length, 5);
    expect(r.calls.single.name, 'slack');
    expect(r.calls.single.config['botToken'], '<secret:SLACK>');
    expect(r.mockedConnectors, ['slack']);
    expect(r.notes, hasLength(1));
  });

  test(
      'the executed nodes leave out skipped ones and count a completed wait once',
      () {
    expect(TestRunResult.fromJson(json).executed, ['s', 'rule', 'approve']);
  });

  test('a node shows its last step: a completed wait replaces the parked one',
      () {
    final r = TestRunResult.fromJson(json);
    expect(r.outputsOf('rule'), {'level': 'high'});
    expect(r.outputsOf('approve'), {'approved': true});
    expect(r.outcomeOf('approve'), 'COMPLETED');
    expect(r.outputsOf('nope'), isEmpty);
    expect(r.outcomeOf('nope'), isNull);
  });

  test('a sparse or odd response does not throw', () {
    final r = TestRunResult.fromJson({
      'status': 5,
      'steps': 'x',
      'calls': [1],
      'variables': []
    });
    expect(r.steps, isEmpty);
    expect(r.executed, isEmpty);
    expect(r.variables, isEmpty);
    expect(r.calls.single.name, '');
  });

  test(
      'typed JSON: empty means an empty object, anything but an object is refused with a reason',
      () {
    expect(parseJsonObject('').value, isEmpty);
    expect(parseJsonObject('  ').error, isNull);
    expect(parseJsonObject('{"a": 1}').value, {'a': 1});
    expect(parseJsonObject('[1]').error, contains('JSON object'));
    expect(parseJsonObject('"x"').value, isNull);
    final bad = parseJsonObject('{"a": ');
    expect(bad.value, isNull);
    expect(bad.error, startsWith('Not valid JSON'));
  });

  test('the request body leaves out what was not given', () {
    expect(testRunBody(processId: 'p'),
        {'processId': 'p', 'input': <String, dynamic>{}});
    final body = testRunBody(processId: 'p', input: {
      'a': 1
    }, connectors: {
      'slack': {'ok': true}
    }, waits: {
      'n': {}
    });
    expect(
        body.keys, containsAll(['processId', 'input', 'connectors', 'waits']));
  });
}
