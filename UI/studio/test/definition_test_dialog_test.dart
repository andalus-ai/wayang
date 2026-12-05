import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wayang_studio/features/api/api_client.dart';
import 'package:wayang_studio/features/runs/test_run.dart';
import 'package:wayang_studio/features/studio/wayang_repository.dart';
import '../../packages/wy_schema/lib/definitions/definition_test_dialog.dart';
import 'package:wayang_studio/models/wayang.dart';
import 'package:wayang_studio/providers/app_providers.dart';

class _Repo extends WayangRepository {
  _Repo(this.reply, {this.fail = false})
      : super(ApiClient(const ApiConfig(baseUrl: 'http://localhost:0')));
  final Map<String, dynamic> reply;
  final bool fail;
  final bodies = <Map<String, dynamic>>[];

  @override
  Future<TestRunResult> testRun(Map<String, dynamic> body) async {
    bodies.add(body);
    if (fail) throw StateError('boom');
    return TestRunResult.fromJson(reply);
  }
}

final _pipelineReply = {
  'processId': 'wayang-test-run',
  'status': 'COMPLETED',
  'steps': [
    {
      'nodeId': 'eip',
      'outcome': 'COMPLETED',
      'outputs': {
        'count': 1,
        'messages': [
          {
            'headers': {},
            'body': {'amount': 1200, 'tier': 'big'}
          },
        ],
        'trace': [
          {
            'index': 0,
            'step': 'Filter',
            'count': 1,
            'messages': [
              {
                'headers': {},
                'body': {'amount': 1200}
              }
            ]
          },
          {
            'index': 1,
            'step': 'Enricher',
            'count': 1,
            'messages': [
              {
                'headers': {},
                'body': {'amount': 1200, 'tier': 'big'}
              }
            ]
          },
        ],
      },
    },
  ],
  'mockedConnectors': ['slack'],
  'notes': ['The pipeline ran as the only node.'],
};

final _agentReply = {
  'processId': 'wayang-test-run',
  'status': 'COMPLETED',
  'steps': [
    {
      'nodeId': 'agent',
      'outcome': 'COMPLETED',
      'outputs': {'output': 'canned answer'}
    },
  ],
  'calls': [
    {
      'kind': 'agent',
      'name': 'helper',
      'config': {},
      'inputs': {'prompt': 'Summarise refunds'}
    },
  ],
  'mockedAgents': ['helper'],
};

void main() {
  Future<_Repo> open(
      WidgetTester tester, DefinitionKind kind, Map<String, dynamic> reply,
      {bool fail = false}) async {
    final repo = _Repo(reply, fail: fail);
    await tester.pumpWidget(ProviderScope(
      overrides: [repositoryProvider.overrideWithValue(repo)],
      child: MaterialApp(
        home: Scaffold(
          body: Builder(
            builder: (context) => TextButton(
                onPressed: () =>
                    showDefinitionTestDialog(context, kind: kind, id: 'orders'),
                child: const Text('open')),
          ),
        ),
      ),
    ));
    await tester.tap(find.text('open'));
    await tester.pumpAndSettle();
    return repo;
  }

  test(
      'the parsed result gives the messages after each step, the prompt and the reply',
      () {
    final p = TestRunResult.fromJson(_pipelineReply);
    expect(p.pipelineTrace.map((t) => t.step), ['Filter', 'Enricher']);
    expect(p.pipelineTrace[1].messages.single['body'],
        {'amount': 1200, 'tier': 'big'});
    expect(p.pipelineMessages, hasLength(1));
    final a = TestRunResult.fromJson(_agentReply);
    expect(a.agentPrompt, 'Summarise refunds');
    expect(a.agentReply, 'canned answer');
    final none =
        TestRunResult.fromJson({'processId': 'x', 'status': 'COMPLETED'});
    expect(none.pipelineTrace, isEmpty);
    expect(none.agentPrompt, isNull);
    expect(none.agentReply, isNull);
  });

  test('request bodies carry only what was typed', () {
    expect(pipelineTestBody(pipelineId: 'p', message: {'a': 1}), {
      'pipelineId': 'p',
      'message': {'a': 1}
    });
    expect(
        pipelineTestBody(
            pipelineId: 'p', connectors: {'slack': {}})['connectors'],
        {'slack': {}});
    expect(agentTestBody(agentId: 'a'),
        {'agentId': 'a', 'input': <String, dynamic>{}});
    expect(
        agentTestBody(agentId: 'a', reply: ' ')
            .containsKey('defaultAgentReply'),
        isFalse);
    expect(agentTestBody(agentId: 'a', reply: 'hi')['defaultAgentReply'], 'hi');
  });

  testWidgets(
      'a pipeline run shows the messages after every step and the final messages',
      (tester) async {
    final repo = await open(tester, DefinitionKind.pipeline, _pipelineReply);
    await tester.enterText(
        find.byKey(const ValueKey('def-test-first')), '{"amount": 1200}');
    await tester.tap(find.byKey(const ValueKey('def-test-go')));
    await tester.pumpAndSettle();
    expect(repo.bodies.single, {
      'pipelineId': 'orders',
      'message': {'amount': 1200}
    });
    expect(find.byKey(const ValueKey('def-test-status')), findsOneWidget);
    expect(find.textContaining('STEP 1 · FILTER'), findsOneWidget);
    expect(find.textContaining('STEP 2 · ENRICHER'), findsOneWidget);
    expect(find.byKey(const ValueKey('def-test-out')), findsOneWidget);
    expect(find.text('slack'), findsOneWidget);
    expect(find.textContaining('not stored'), findsOneWidget);
  });

  testWidgets(
      'a pipeline message that is not JSON is explained and nothing is sent',
      (tester) async {
    final repo = await open(tester, DefinitionKind.pipeline, _pipelineReply);
    await tester.enterText(
        find.byKey(const ValueKey('def-test-first')), '{"amount": ');
    await tester.tap(find.byKey(const ValueKey('def-test-go')));
    await tester.pump();
    expect(find.textContaining('Not valid JSON'), findsOneWidget);
    expect(repo.bodies, isEmpty);
  });

  testWidgets('a pipeline body may be any JSON, not only an object',
      (tester) async {
    final repo = await open(tester, DefinitionKind.pipeline, _pipelineReply);
    await tester.enterText(
        find.byKey(const ValueKey('def-test-first')), '"plain text"');
    await tester.tap(find.byKey(const ValueKey('def-test-go')));
    await tester.pumpAndSettle();
    expect(repo.bodies.single['message'], 'plain text');
  });

  testWidgets('an agent run shows the rendered prompt and the canned reply',
      (tester) async {
    final repo = await open(tester, DefinitionKind.agent, _agentReply);
    await tester.enterText(
        find.byKey(const ValueKey('def-test-first')), '{"topic": "refunds"}');
    await tester.enterText(
        find.byKey(const ValueKey('def-test-second')), 'canned answer');
    await tester.tap(find.byKey(const ValueKey('def-test-go')));
    await tester.pumpAndSettle();
    expect(repo.bodies.single, {
      'agentId': 'orders',
      'input': {'topic': 'refunds'},
      'defaultAgentReply': 'canned answer'
    });
    expect(find.text('Summarise refunds'), findsOneWidget);
    expect(find.text('canned answer'), findsOneWidget);
  });

  testWidgets('an agent input that is not an object is refused before sending',
      (tester) async {
    final repo = await open(tester, DefinitionKind.agent, _agentReply);
    await tester.enterText(find.byKey(const ValueKey('def-test-first')), '[1]');
    await tester.tap(find.byKey(const ValueKey('def-test-go')));
    await tester.pump();
    expect(find.textContaining('Must be a JSON object'), findsOneWidget);
    expect(repo.bodies, isEmpty);
  });

  testWidgets('a server failure stays in the form and Run again returns to it',
      (tester) async {
    await open(tester, DefinitionKind.pipeline, _pipelineReply, fail: true);
    await tester.tap(find.byKey(const ValueKey('def-test-go')));
    await tester.pumpAndSettle();
    expect(find.byKey(const ValueKey('def-test-go')), findsOneWidget);
    expect(find.textContaining('boom'), findsOneWidget);
  });

  testWidgets('Run again goes back to the form with what was typed',
      (tester) async {
    await open(tester, DefinitionKind.agent, _agentReply);
    await tester.enterText(
        find.byKey(const ValueKey('def-test-first')), '{"topic": "x"}');
    await tester.tap(find.byKey(const ValueKey('def-test-go')));
    await tester.pumpAndSettle();
    await tester.tap(find.byKey(const ValueKey('def-test-again')));
    await tester.pumpAndSettle();
    expect(find.byKey(const ValueKey('def-test-go')), findsOneWidget);
    expect(find.text('{"topic": "x"}'), findsOneWidget);
  });
}
