import 'dart:convert';
import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import '../../packages/wy_schema/lib/definitions/agent_builder.dart';

/// Give the guided editor a predictable desktop-sized viewport for section navigation tests.
void tallViewport(WidgetTester tester) {
  tester.view.physicalSize = const Size(900, 4000);
  tester.view.devicePixelRatio = 1;
  addTearDown(tester.view.resetPhysicalSize);
  addTearDown(tester.view.resetDevicePixelRatio);
}

Future<void> selectAgentSection(WidgetTester tester, String section) async {
  await tester.tap(
    find.byKey(ValueKey('agent-builder-section-$section')),
  );
  await tester.pumpAndSettle();
}

void main() {

  testWidgets('agent tool picker searches saved agents and preserves unknown config', (tester) async {
    final controller = TextEditingController(text: jsonEncode({
      'id': 'parent-agent',
      'tools': [{
        'name': 'delegate_support',
        'type': 'agent',
        'config': {'agent': 'old-agent', 'customOption': {'keep': true}},
      }],
    }));
    addTearDown(controller.dispose);
    tallViewport(tester);

    await tester.pumpWidget(MaterialApp(home: Scaffold(
      body: AgentBuilder(
        controller: controller,
        id: 'parent-agent',
        loadAgentChoices: () async => const [
          AgentBuilderAgentChoice(id: 'parent-agent', name: 'Parent'),
          AgentBuilderAgentChoice(id: 'support-1', name: 'Support', projectName: 'Customer Ops'),
          AgentBuilderAgentChoice(id: 'research-1', name: 'Research', projectName: 'Labs'),
        ],
      ),
    )));
    await tester.pumpAndSettle();
    await selectAgentSection(tester, 'capabilities');

    expect(find.text('Configured agent ID: old-agent'), findsOneWidget);
    expect(find.byKey(const ValueKey('agent-tool-unavailable')), findsOneWidget);
    await tester.tap(find.byKey(const ValueKey('agent-tool-agent-picker')));
    await tester.pumpAndSettle();
    await tester.enterText(find.byKey(const ValueKey('agent-tool-agent-search')), 'customer');
    await tester.pumpAndSettle();
    expect(find.byKey(const ValueKey('agent-tool-choice-support-1')), findsOneWidget);
    expect(find.byKey(const ValueKey('agent-tool-choice-research-1')), findsNothing);
    await tester.tap(find.byKey(const ValueKey('agent-tool-choice-support-1')));
    await tester.pumpAndSettle();

    final doc = jsonDecode(controller.text) as Map;
    final config = ((doc['tools'] as List).single as Map)['config'] as Map;
    expect(config['agent'], 'support-1');
    expect(config['customOption'], {'keep': true});
  });

  testWidgets('agent tool picker reports discovery errors without clearing its reference', (tester) async {
    final controller = TextEditingController(text: jsonEncode({
      'id': 'parent-agent',
      'tools': [{
        'name': 'delegate_support',
        'type': 'agent',
        'config': {'agent': 'support-1'},
      }],
    }));
    addTearDown(controller.dispose);
    tallViewport(tester);

    await tester.pumpWidget(MaterialApp(home: Scaffold(
      body: AgentBuilder(
        controller: controller,
        id: 'parent-agent',
        loadAgentChoices: () async => throw StateError('offline'),
      ),
    )));
    await tester.pumpAndSettle();
    await selectAgentSection(tester, 'capabilities');

    expect(find.byKey(const ValueKey('agent-tool-catalog-error')), findsOneWidget);
    expect(find.text('Configured agent ID: support-1'), findsOneWidget);
    expect(((jsonDecode(controller.text) as Map)['tools'] as List).single['config']['agent'], 'support-1');
  });

  testWidgets('runtime limits are progressively disclosed and retain stored values', (tester) async {
    final controller = TextEditingController(text: '{"id":"support","name":"Support","model":"provider/model","maxSteps":12,"timeoutSeconds":90}');
    addTearDown(controller.dispose);
    tallViewport(tester);

    await tester.pumpWidget(MaterialApp(home: Scaffold(body: AgentBuilder(controller: controller))));
    await tester.pumpAndSettle();
    await selectAgentSection(tester, 'runtime');

    expect(find.byKey(const ValueKey('agent-runtime-limits')), findsOneWidget);
    expect(find.text('Max steps (1-50)'), findsNothing);
    expect(find.text('Timeout seconds (1-3600)'), findsNothing);

    await tester.tap(find.byKey(const ValueKey('agent-runtime-limits')));
    await tester.pumpAndSettle();

    expect(find.text('Max steps (1-50)'), findsOneWidget);
    expect(find.text('Timeout seconds (1-3600)'), findsOneWidget);
    expect(find.text('12'), findsOneWidget);
    expect(find.text('90'), findsOneWidget);
  });

  testWidgets('runtime limits can be changed without discarding unrelated fields', (tester) async {
    final controller = TextEditingController(text: '{"id":"support","name":"Support","model":"provider/model","custom":{"flag":true}}');
    addTearDown(controller.dispose);
    tallViewport(tester);

    await tester.pumpWidget(MaterialApp(home: Scaffold(body: AgentBuilder(controller: controller))));
    await tester.pumpAndSettle();
    await selectAgentSection(tester, 'runtime');
    await tester.tap(find.byKey(const ValueKey('agent-runtime-limits')));
    await tester.pumpAndSettle();
    await tester.enterText(find.byKey(const ValueKey('maxSteps-0')), '18');
    await tester.pump();

    final doc = Map<String, dynamic>.from((const JsonDecoder().convert(controller.text)) as Map);
    expect(doc['maxSteps'], 18);
    expect(doc['custom'], {'flag': true});
    expect(doc['name'], 'Support');
  });
  testWidgets('agent editor gives each configuration area a clear visual heading', (tester) async {
    final controller = TextEditingController(text: '{"name":"Support","model":"provider/model"}');
    addTearDown(controller.dispose);
    tallViewport(tester);

    await tester.pumpWidget(MaterialApp(home: Scaffold(body: AgentBuilder(controller: controller))));
    await tester.pumpAndSettle();

    expect(find.byKey(const ValueKey('agent-section-basics')), findsOneWidget);
    expect(find.byKey(const ValueKey('agent-section-persona')), findsOneWidget);
    expect(find.byKey(const ValueKey('agent-section-instructions')), findsOneWidget);
    expect(find.text('Give your agent a name and choose its model'), findsOneWidget);

    await selectAgentSection(tester, 'capabilities');
    expect(find.byKey(const ValueKey('agent-section-skills')), findsOneWidget);
    expect(find.byKey(const ValueKey('agent-section-tools')), findsOneWidget);

    await selectAgentSection(tester, 'guardrails');
    expect(find.byKey(const ValueKey('agent-section-guardrails')), findsOneWidget);
  });

  testWidgets('tool JSON configuration is tucked into an advanced section and retains its values', (tester) async {
    final controller = TextEditingController(text: jsonEncode({
      'name': 'Support',
      'model': 'provider/model',
      'tools': [
        {'name': 'lookup', 'type': 'http', 'description': 'Look up a record', 'config': {'url': 'https://example.test', 'method': 'GET'}}
      ]
    }));
    addTearDown(controller.dispose);
    tallViewport(tester);

    await tester.pumpWidget(MaterialApp(home: Scaffold(body: AgentBuilder(controller: controller))));
    await tester.pumpAndSettle();
    await selectAgentSection(tester, 'capabilities');

    final advanced = find.byKey(const ValueKey('tool0-advanced-config'));
    expect(advanced, findsOneWidget);
    expect(find.text(r'Config (JSON; use ${secret:NAME} for credentials)'), findsNothing);

    await tester.tap(advanced);
    await tester.pumpAndSettle();

    expect(find.text(r'Config (JSON; use ${secret:NAME} for credentials)'), findsOneWidget);
    final doc = Map<String, dynamic>.from(jsonDecode(controller.text) as Map);
    expect((doc['tools'] as List).first['config'], {'url': 'https://example.test', 'method': 'GET'});
  });

  testWidgets('selected skills are removable and missing published references are identified without rewriting the document', (tester) async {
    final controller = TextEditingController(text: jsonEncode({
      'id': 'support',
      'model': 'provider/model',
      'skills': ['tone', 'legacy-skill'],
      'custom': {'keep': true},
    }));
    addTearDown(controller.dispose);
    tallViewport(tester);

    await tester.pumpWidget(MaterialApp(home: Scaffold(
      body: AgentBuilder(controller: controller, loadSkillIds: () async => ['tone', 'refunds']),
    )));
    await tester.pumpAndSettle();
    await selectAgentSection(tester, 'capabilities');

    expect(find.byKey(const ValueKey('selected-skill-tone')), findsOneWidget);
    expect(find.byKey(const ValueKey('selected-skill-legacy-skill')), findsOneWidget);
    expect(find.text('This skill is not in the published skill catalog'), findsNothing);
    expect(find.byKey(const ValueKey('skill-refunds')), findsOneWidget);

    await tester.tap(find.byKey(const ValueKey('selected-skill-legacy-skill')).hitTestable());
    await tester.pumpAndSettle();
    // The unavailable reference is retained until the user explicitly removes it.
    expect((jsonDecode(controller.text) as Map)['skills'], ['tone', 'legacy-skill']);

    await tester.tap(find.byTooltip('This skill is not in the published skill catalog'));
    await tester.pumpAndSettle();
    final doc = jsonDecode(controller.text) as Map;
    expect(doc['skills'], ['tone']);
    expect(doc['custom'], {'keep': true});
  });


  testWidgets('MCP tool picker warns when saved model schema differs from imported schema', (tester) async {
    final controller = TextEditingController(text: jsonEncode({
      'id': 'assistant',
      'tools': [{
        'name': 'crm_lookup',
        'type': 'mcp',
        'config': {
          'url': 'https://wayang.example.test/mcp',
          'tool': 'find_customer',
          'parameters': {
            'type': 'object',
            'properties': {'customerId': {'type': 'string'}},
          },
        },
      }],
    }));
    addTearDown(controller.dispose);
    tallViewport(tester);
    await tester.pumpWidget(MaterialApp(home: Scaffold(
      body: AgentBuilder(
        controller: controller,
        loadMcpServers: () async => const [
          McpServerChoice(
            id: 'crm',
            title: 'CRM tools',
            endpoint: 'https://wayang.example.test/mcp',
            tools: [
              McpToolChoice(
                name: 'find_customer',
                description: 'Find a customer.',
                arguments: ['email'],
                inputSchema: {
                  'type': 'object',
                  'required': ['email'],
                  'properties': {'email': {'type': 'string'}},
                },
                readOnly: true,
                destructive: false,
              ),
            ],
          ),
        ],
      ),
    )));
    await tester.pumpAndSettle();
    await selectAgentSection(tester, 'capabilities');

    expect(find.byKey(const ValueKey('mcp-schema-drift-warning')), findsOneWidget);
    expect(find.textContaining('differs from the latest imported MCP schema'), findsOneWidget);
  });


  testWidgets('rag-search exposes guided knowledge settings and preserves other connector configuration', (tester) async {
    final controller = TextEditingController(text: jsonEncode({
      'id': 'assistant',
      'tools': [{
        'name': 'search_docs',
        'type': 'rag-search',
        'description': 'Search docs',
        'config': {
          'knowledge': 'handbook',
          'retrieval': {'method': 'bm25', 'topK': 5, 'mmr': true},
          'customConnectorOption': 'keep-me',
        },
      }],
    }));
    addTearDown(controller.dispose);
    tester.view.physicalSize = const Size(900, 2200);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);

    await tester.pumpWidget(MaterialApp(home: Scaffold(body: AgentBuilder(controller: controller))));
    await tester.pumpAndSettle();
    await selectAgentSection(tester, 'capabilities');
    expect(find.text('Knowledge retrieval'), findsOneWidget);
    expect(find.textContaining('It does not upload or ingest files.'), findsOneWidget);

    await tester.enterText(find.byKey(const ValueKey('rag-search_docs-knowledge-0')), 'handbook-v2');
    await tester.pump();
    var doc = jsonDecode(controller.text) as Map;
    var config = (doc['tools'] as List).single['config'] as Map;
    expect(config['knowledge'], 'handbook-v2');
    expect(config['customConnectorOption'], 'keep-me');

    await tester.tap(find.byKey(const ValueKey('rag-search_docs-method')));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Hybrid · keyword + semantic').last);
    await tester.pumpAndSettle();
    doc = jsonDecode(controller.text) as Map;
    config = (doc['tools'] as List).single['config'] as Map;
    expect((config['retrieval'] as Map)['method'], 'hybrid');
    expect((config['retrieval'] as Map)['mmr'], true);
  });



testWidgets('mcp tools expose guided endpoint and operation settings while preserving advanced config', (tester) async {
  final controller = TextEditingController(text: jsonEncode({
    'id': 'assistant',
    'tools': [{
      'name': 'remote_lookup', 'type': 'mcp', 'description': 'Use a remote tool',
      'config': {
        'url': 'https://mcp.example.test/mcp', 'tool': 'find_customer',
        'headers': {'Authorization': r'Bearer ${secret:MCP_TOKEN}'},
        'timeoutMs': 12000, 'customOption': 'keep-me',
      },
    }],
  }));
  addTearDown(controller.dispose);
  tester.view.physicalSize = const Size(900, 2200);
  tester.view.devicePixelRatio = 1;
  addTearDown(tester.view.resetPhysicalSize);

  await tester.pumpWidget(MaterialApp(home: Scaffold(body: AgentBuilder(controller: controller))));
  await tester.pumpAndSettle();
    await selectAgentSection(tester, 'capabilities');
  expect(find.text('MCP server connection'), findsOneWidget);
  expect(find.textContaining('does not create, authenticate or health-check'), findsOneWidget);
  await tester.enterText(find.byKey(const ValueKey('mcp-remote_lookup-url-0')), 'https://mcp-v2.example.test/mcp');
  await tester.pump();
  var doc = jsonDecode(controller.text) as Map;
  var config = (doc['tools'] as List).single['config'] as Map;
  expect(config['url'], 'https://mcp-v2.example.test/mcp');
  expect(config['headers'], {'Authorization': r'Bearer ${secret:MCP_TOKEN}'});
  expect(config['timeoutMs'], 12000);
  expect(config['customOption'], 'keep-me');

  await tester.tap(find.byKey(const ValueKey('mcp-remote_lookup-operation')));
  await tester.pumpAndSettle();
  await tester.tap(find.text('List available tools').last);
  await tester.pumpAndSettle();
  doc = jsonDecode(controller.text) as Map;
  config = (doc['tools'] as List).single['config'] as Map;
  expect(config['operation'], 'listTools');
  expect(config['tool'], 'find_customer');
  expect(config['parameters'], {
    'type': 'object',
    'required': ['email'],
    'properties': {
      'email': {'type': 'string', 'description': 'Customer email address.'},
      'includeOrders': {'type': 'boolean'},
    },
  });
  expect(config['customOption'], 'keep-me');
});

testWidgets('skill compatibility compares published prerequisites with configured agent tool types', (tester) async {
  final controller = TextEditingController(text: jsonEncode({
    'id': 'assistant',
    'skills': ['slack-helper', 'mail-helper', 'unknown-helper'],
    'tools': [
      {'name': 'post_message', 'type': 'slack'},
    ],
    'custom': {'keep': true},
  }));
  addTearDown(controller.dispose);
  tallViewport(tester);

  await tester.pumpWidget(MaterialApp(home: Scaffold(
    body: AgentBuilder(
      controller: controller,
      loadSkillRequirements: (ids) async => {
        'slack-helper': ['slack'],
        'mail-helper': ['gmail'],
      },
    ),
  )));
  await tester.pumpAndSettle();
    await selectAgentSection(tester, 'capabilities');

  expect(find.text('slack · configured'), findsOneWidget);
  expect(find.text('gmail · missing'), findsOneWidget);
  expect(find.text('unknown-helper · prerequisites unavailable'), findsOneWidget);
  expect(find.textContaining('does not confirm connectivity'), findsOneWidget);

  final doc = jsonDecode(controller.text) as Map;
  expect(doc['skills'], ['slack-helper', 'mail-helper', 'unknown-helper']);
  expect(doc['tools'], [
    {'name': 'post_message', 'type': 'slack'},
  ]);
  expect(doc['custom'], {'keep': true});
});

testWidgets('skill compatibility reports metadata loading failures as unknown', (tester) async {
  final controller = TextEditingController(text: jsonEncode({
    'skills': ['finance'],
  }));
  addTearDown(controller.dispose);
  tallViewport(tester);

  await tester.pumpWidget(MaterialApp(home: Scaffold(
    body: AgentBuilder(
      controller: controller,
      loadSkillRequirements: (_) async => throw StateError('offline'),
    ),
  )));
  await tester.pumpAndSettle();
    await selectAgentSection(tester, 'capabilities');

  expect(find.textContaining('could not be inspected'), findsOneWidget);
  expect((jsonDecode(controller.text) as Map)['skills'], ['finance']);
});

testWidgets('MCP settings can select a saved Wayang server without replacing advanced credentials', (tester) async {
  final controller = TextEditingController(text: jsonEncode({
    'id': 'assistant',
    'tools': [{
      'name': 'remote_lookup', 'type': 'mcp',
      'config': {
        'url': 'https://manual.example.test/mcp',
        'tool': 'find_customer',
        'headers': {'Authorization': r'Bearer ${secret:MCP_TOKEN}'},
        'timeoutMs': 12000,
      },
    }],
  }));
  addTearDown(controller.dispose);
  tester.view.physicalSize = const Size(900, 2200);
  tester.view.devicePixelRatio = 1;
  addTearDown(tester.view.resetPhysicalSize);
  await tester.pumpWidget(MaterialApp(home: Scaffold(
    body: AgentBuilder(
      controller: controller,
      loadMcpServers: () async => const [
        McpServerChoice(id: 'crm', title: 'CRM tools', endpoint: 'https://wayang.example.test/api/v1/mcp/servers/crm/mcp'),
      ],
    ),
  )));
  await tester.pumpAndSettle();
    await selectAgentSection(tester, 'capabilities');
  await tester.tap(find.byKey(const ValueKey('mcp-remote_lookup-saved-server')));
  await tester.pumpAndSettle();
  await tester.tap(find.text('CRM tools · crm').last);
  await tester.pumpAndSettle();
  final doc = jsonDecode(controller.text) as Map;
  final config = ((doc['tools'] as List).single as Map)['config'] as Map;
  expect(config['url'], 'https://wayang.example.test/api/v1/mcp/servers/crm/mcp');
  expect(config['tool'], 'find_customer');
  expect(config['headers'], {'Authorization': r'Bearer ${secret:MCP_TOKEN}'});
  expect(config['timeoutMs'], 12000);
});


testWidgets('MCP tool picker shows imported operation metadata and stores selected tool', (tester) async {
  final controller = TextEditingController(text: jsonEncode({
    'id': 'assistant',
    'tools': [{
      'name': 'crm_lookup', 'type': 'mcp',
      'config': {'url': 'https://wayang.example.test/mcp'},
    }],
  }));
  addTearDown(controller.dispose);
  tallViewport(tester);
  await tester.pumpWidget(MaterialApp(home: Scaffold(
    body: AgentBuilder(
      controller: controller,
      loadMcpServers: () async => const [
        McpServerChoice(
          id: 'crm',
          title: 'CRM tools',
          endpoint: 'https://wayang.example.test/mcp',
          tools: [
            McpToolChoice(
              name: 'find_customer',
              description: 'Find a customer by email address.',
              arguments: ['email', 'includeOrders'],
              inputSchema: {
                'type': 'object',
                'required': ['email'],
                'properties': {
                  'email': {'type': 'string', 'description': 'Customer email address.'},
                  'includeOrders': {'type': 'boolean'},
                },
              },
              readOnly: true,
              destructive: false,
            ),
            McpToolChoice(
              name: 'delete_customer',
              description: 'Delete a customer record.',
              arguments: ['customerId'],
              readOnly: false,
              destructive: true,
            ),
          ],
        ),
      ],
    ),
  )));
  await tester.pumpAndSettle();
    await selectAgentSection(tester, 'capabilities');

  expect(find.byKey(const ValueKey('mcp-crm_lookup-remote-tool-picker')), findsOneWidget);
  await tester.tap(find.byKey(const ValueKey('mcp-crm_lookup-remote-tool-picker')));
  await tester.pumpAndSettle();
  await tester.tap(find.text('find_customer').last);
  await tester.pumpAndSettle();

  expect(find.text('Find a customer by email address.'), findsOneWidget);
  expect(find.textContaining('Arguments: email, includeOrders'), findsOneWidget);
  expect(find.text('Read-only'), findsOneWidget);
  await tester.tap(find.byKey(const ValueKey('mcp-crm_lookup-apply-input-schema')));
  await tester.pumpAndSettle();
  final doc = jsonDecode(controller.text) as Map;
  final config = ((doc['tools'] as List).single as Map)['config'] as Map;
  expect(config['tool'], 'find_customer');
  expect(config['parameters'], {
    'type': 'object',
    'required': ['email'],
    'properties': {
      'email': {'type': 'string', 'description': 'Customer email address.'},
      'includeOrders': {'type': 'boolean'},
    },
  });
});
}
