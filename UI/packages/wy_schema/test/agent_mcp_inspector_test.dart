import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wy_definition/agent_blueprint/agent_model.dart';
import 'package:wy_definition/agent_blueprint/agent_mcp_inspector.dart';

void main() {
  testWidgets('selects imported server tool and applies its input schema', (
    tester,
  ) async {
    Map<String, dynamic>? changed;
    const node = AgentNode(
      id: 'tool:0:lookup',
      title: 'lookup',
      description: 'mcp',
      zone: AgentZone.actions,
      kind: AgentNodeKind.tool,
      sourceIndex: 0,
      toolType: 'mcp',
      toolConfig: {
        'url': 'https://support.example/mcp',
        'tool': 'lookup_order',
        'custom': 'preserve',
      },
    );
    final servers = Future.value(const [
      AgentMcpServer(
        id: 'support',
        title: 'Support',
        endpoint: 'https://support.example/mcp',
        tools: [
          AgentMcpTool(
            name: 'lookup_order',
            description: 'Find an order by reference',
            inputSchema: {
              'type': 'object',
              'properties': {
                'reference': {'type': 'string'},
              },
            },
            readOnly: true,
          ),
        ],
      ),
    ]);

    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: SingleChildScrollView(
            child: AgentMcpInspector(
              node: node,
              servers: servers,
              onChanged: (_, config) => changed = config,
            ),
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('Support · support'), findsOneWidget);
    expect(find.text('Find an order by reference'), findsOneWidget);
    expect(find.text('Read-only'), findsOneWidget);
    await tester.tap(
      find.byKey(const ValueKey('blueprint-mcp-apply-schema-tool:0:lookup')),
    );
    await tester.pump();
    expect(changed?['custom'], 'preserve');
    expect(changed?['parameters'], {
      'type': 'object',
      'properties': {
        'reference': {'type': 'string'},
      },
    });
    expect(
      find.textContaining('Never paste tokens or passwords'),
      findsOneWidget,
    );
  });

  testWidgets(
    'manual endpoint and tool editing remain available without saved metadata',
    (tester) async {
      Map<String, dynamic>? changed;
      const node = AgentNode(
        id: 'tool:0:manual',
        title: 'manual',
        description: 'mcp',
        zone: AgentZone.actions,
        kind: AgentNodeKind.tool,
        sourceIndex: 0,
        toolType: 'mcp',
        toolConfig: {},
      );

      await tester.pumpWidget(
        MaterialApp(
          home: Scaffold(
            body: SingleChildScrollView(
              child: AgentMcpInspector(
                node: node,
                servers: null,
                onChanged: (_, config) => changed = config,
              ),
            ),
          ),
        ),
      );
      await tester.enterText(
        find.byKey(const ValueKey('blueprint-mcp-url-tool:0:manual')),
        'https://manual.example/mcp',
      );
      await tester.testTextInput.receiveAction(TextInputAction.done);
      await tester.pump();
      expect(changed?['url'], 'https://manual.example/mcp');
    },
  );
}
