import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:wy_definition/agent_blueprint/agent_canvas.dart';
import 'package:wy_definition/agent_blueprint/agent_catalog_model.dart';

void main() {
  testWidgets(
    'selects and repositions configured blocks without changing JSON',
    (tester) async {
      final controller = TextEditingController(
        text: jsonEncode({
          'id': 'support',
          'name': 'Support agent',
          'model': 'provider/model',
          'tools': [
            {
              'name': 'lookup',
              'type': 'http',
              'description': 'Find an order',
              'needsApproval': true,
              'config': {'apiKey': 'must-not-be-rendered'},
            },
            {
              'name': 'call_support_agent',
              'type': 'agent',
              'description': 'Ask the support agent for help',
              'config': {
                'agent': 'support-agent-id',
                'apiKey': 'delegation-secret-must-not-render',
              },
            },
          ],
          'skills': ['refund-policy'],
        }),
      );
      addTearDown(controller.dispose);
      final original = controller.text;

      await tester.view.setPhysicalSize(const Size(1400, 1000));
      await tester.view.setDevicePixelRatio(1);
      addTearDown(tester.view.resetPhysicalSize);
      addTearDown(tester.view.resetDevicePixelRatio);

      await tester.pumpWidget(
        MaterialApp(
          home: Scaffold(
            body: SizedBox(
              width: 1300,
              height: 900,
              child: AgentCanvas(
                controller: controller,
                toolCatalog: Future.value(const [
                  AgentToolCatalogItem(
                    type: 'http',
                    label: 'HTTP request',
                    description: 'Call an HTTP endpoint',
                    category: 'Network',
                    source: 'built-in',
                  ),
                ]),
                skillCatalog: Future.value(const ['refund-policy', 'research']),
                onAddTool: (_) {},
                onRemoveTool: (_) {},
                onUpdateTool: (_, __, ___, ____) {},
                onUpdateToolConfig: (_, __) {},
                onUpdateAgent: ({
                  required name,
                  required role,
                  required tone,
                  required language,
                  required boundaries,
                  required systemPrompt,
                  required inputTemplate,
                }) {},
                onUpdateModel: (_) {},
                onUpdateRuntime: ({
                  required maxSteps,
                  required timeoutSeconds,
                }) {},
                onUpdateGuardrails: ({
                  required maxOutputChars,
                  required redact,
                  required blockedTerms,
                }) {},

                mcpServers: null,
                onUpdateMcpConfig: (_, __) {},
                onAddSkill: (_) {},
                onRemoveSkill: (_) {},
              ),
            ),
          ),
        ),
      );

      expect(find.text('Agent Blueprint'), findsOneWidget);
      expect(find.text('Capability catalog'), findsOneWidget);
      expect(find.byTooltip('Zoom in'), findsOneWidget);
      final zoomBefore = tester.widget<Text>(find.textContaining('%')).data;
      await tester.tap(find.byTooltip('Zoom in'));
      await tester.pumpAndSettle();
      final zoomAfter = tester.widget<Text>(find.textContaining('%')).data;
      expect(zoomAfter, isNot(zoomBefore));
      final semanticsHandle = tester.ensureSemantics();
      addTearDown(semanticsHandle.dispose);
      expect(
        find.bySemanticsLabel(RegExp('Identity capability')),
        findsOneWidget,
      );
      expect(find.text('Support agent'), findsOneWidget);
      expect(find.text('provider/model'), findsOneWidget);
      expect(find.text('lookup'), findsOneWidget);
      expect(find.text('call_support_agent'), findsOneWidget);
      expect(find.byTooltip('Delegation capability'), findsOneWidget);
      expect(find.byIcon(Icons.account_tree_outlined), findsOneWidget);
      expect(
        find.bySemanticsLabel(RegExp('Delegation capability')),
        findsOneWidget,
      );
      expect(find.text('refund-policy'), findsOneWidget);
      expect(find.text('Needs setup'), findsNothing);
      expect(find.textContaining('must-not-be-rendered'), findsNothing);

      await tester.tap(find.text('call_support_agent'));
      await tester.pumpAndSettle();
      expect(
        find.text('Saved agent reference: support-agent-id'),
        findsOneWidget,
      );
      expect(
        find.textContaining('delegation-secret-must-not-render'),
        findsNothing,
      );

      await tester.tap(find.text('lookup'));
      await tester.pumpAndSettle();
      expect(
        find.text('http · Find an order · Human approval required'),
        findsOneWidget,
      );

      await tester.tap(find.text('provider/model'));
      await tester.pumpAndSettle();
      expect(find.text('Move block'), findsOneWidget);

      await tester.drag(find.text('provider/model'), const Offset(30, 24));
      await tester.pumpAndSettle();
      expect(controller.text, original);

      await tester.tap(find.byTooltip('Move right'));
      await tester.pumpAndSettle();
      expect(controller.text, original);

      await tester.tap(find.text('Support agent'));
      await tester.pumpAndSettle();
      final focusedCard = tester.widget<Card>(
        find
            .ancestor(
              of: find.text('Support agent'),
              matching: find.byType(Card),
            )
            .first,
      );
      expect((focusedCard.shape! as RoundedRectangleBorder).side.width, 3);
      final beforeKeyboardMove = tester.getTopLeft(find.text('Support agent'));
      final zoomText = tester.widget<Text>(find.textContaining('%')).data!;
      final zoomScale = int.parse(zoomText.replaceAll('%', '')) / 100;
      await tester.sendKeyEvent(LogicalKeyboardKey.arrowRight);
      await tester.pumpAndSettle();
      final afterKeyboardMove = tester.getTopLeft(find.text('Support agent'));
      expect(
        afterKeyboardMove.dx,
        closeTo(beforeKeyboardMove.dx + 8 * zoomScale, .1),
      );

      await tester.sendKeyDownEvent(LogicalKeyboardKey.controlLeft);
      await tester.sendKeyEvent(LogicalKeyboardKey.keyZ);
      await tester.sendKeyUpEvent(LogicalKeyboardKey.controlLeft);
      await tester.pumpAndSettle();
      final afterUndo = tester.getTopLeft(find.text('Support agent'));
      expect(afterUndo.dx, beforeKeyboardMove.dx);

      await tester.sendKeyDownEvent(LogicalKeyboardKey.controlLeft);
      await tester.sendKeyDownEvent(LogicalKeyboardKey.shiftLeft);
      await tester.sendKeyEvent(LogicalKeyboardKey.keyZ);
      await tester.sendKeyUpEvent(LogicalKeyboardKey.shiftLeft);
      await tester.sendKeyUpEvent(LogicalKeyboardKey.controlLeft);
      await tester.pumpAndSettle();
      final afterRedo = tester.getTopLeft(find.text('Support agent'));
      expect(afterRedo.dx, afterKeyboardMove.dx);
      expect(controller.text, original);

      await tester.tap(find.byTooltip('Find block'));
      await tester.pumpAndSettle();
      expect(find.text('Find a block'), findsOneWidget);
      await tester.enterText(find.byType(TextField), 'refund-policy');
      await tester.pumpAndSettle();
      expect(find.text('No matching blocks'), findsNothing);
      await tester.tap(find.text('refund-policy').last);
      await tester.pumpAndSettle();
      expect(find.text('Find a block'), findsNothing);
      expect(controller.text, original);

      await tester.tap(find.byTooltip('Block actions').first);
      await tester.pumpAndSettle();
      expect(find.text('Center in canvas'), findsOneWidget);
      expect(find.text('Select for inspector'), findsOneWidget);
      await tester.tap(find.text('Select for inspector'));
      await tester.pumpAndSettle();
      expect(controller.text, original);

      await tester.tap(find.byTooltip('Canvas options'));
      await tester.pumpAndSettle();
      expect(find.text('Fit entire blueprint'), findsOneWidget);
      expect(find.text('Actions'), findsWidgets);
      expect(find.text('Skills'), findsWidgets);
      await tester.tap(find.text('Actions').last);
      await tester.pumpAndSettle();
      expect(controller.text, original);

      await tester.tap(find.byTooltip('Canvas options'));
      await tester.pumpAndSettle();
      await tester.tap(find.text('Fit entire blueprint'));
      await tester.pumpAndSettle();
      expect(controller.text, original);
    },
  );

  testWidgets(
    'large capability groups receive adaptive spacing without hiding blocks',
    (tester) async {
      final tools = List.generate(
        9,
        (index) => {
          'name': 'bulk-tool-$index',
          'type': 'http',
          'description': 'Capability number $index',
        },
      );
      final skills = List.generate(8, (index) => 'bulk-skill-$index');
      final controller = TextEditingController(
        text: jsonEncode({
          'id': 'crowded-agent',
          'name': 'Crowded agent',
          'model': 'provider/model',
          'tools': tools,
          'skills': skills,
        }),
      );
      addTearDown(controller.dispose);
      final original = controller.text;

      await tester.view.setPhysicalSize(const Size(1600, 1200));
      await tester.view.setDevicePixelRatio(1);
      addTearDown(tester.view.resetPhysicalSize);
      addTearDown(tester.view.resetDevicePixelRatio);

      await tester.pumpWidget(
        MaterialApp(
          home: Scaffold(
            body: SizedBox(
              width: 1500,
              height: 1100,
              child: AgentCanvas(
                controller: controller,
                toolCatalog: Future.value(const []),
                skillCatalog: Future.value(const []),
                onAddTool: (_) {},
                onRemoveTool: (_) {},
                onUpdateTool: (_, __, ___, ____) {},
                onUpdateToolConfig: (_, __) {},
                onUpdateAgent: ({
                  required name,
                  required role,
                  required tone,
                  required language,
                  required boundaries,
                  required systemPrompt,
                  required inputTemplate,
                }) {},
                onUpdateModel: (_) {},
                onUpdateRuntime: ({
                  required maxSteps,
                  required timeoutSeconds,
                }) {},
                onUpdateGuardrails: ({
                  required maxOutputChars,
                  required redact,
                  required blockedTerms,
                }) {},
                mcpServers: null,
                onUpdateMcpConfig: (_, __) {},
                onAddSkill: (_) {},
                onRemoveSkill: (_) {},
              ),
            ),
          ),
        ),
      );
      await tester.pumpAndSettle();

      for (var index = 0; index < tools.length; index++) {
        expect(find.text('bulk-tool-$index'), findsOneWidget);
      }
      for (var index = 0; index < skills.length; index++) {
        expect(find.text('bulk-skill-$index'), findsOneWidget);
      }

      final firstTool = tester.getTopLeft(find.text('bulk-tool-0'));
      final secondTool = tester.getTopLeft(find.text('bulk-tool-1'));
      final firstSkill = tester.getTopLeft(find.text('bulk-skill-0'));
      final secondSkill = tester.getTopLeft(find.text('bulk-skill-1'));
      expect(secondTool.dy - firstTool.dy, greaterThan(24));
      expect(secondSkill.dy, greaterThan(firstSkill.dy + 24));

      final firstToolPosition = tester.getTopLeft(find.text('bulk-tool-0'));
      await tester.tap(find.byTooltip('Canvas options'));
      await tester.pumpAndSettle();
      await tester.tap(find.text('Use compact blocks'));
      await tester.pumpAndSettle();
      expect(tester.getTopLeft(find.text('bulk-tool-0')), firstToolPosition);
      expect(controller.text, original);
    },
  );

  testWidgets(
    'compact block density preserves block labels and canonical JSON',
    (tester) async {
      final controller = TextEditingController(
        text: jsonEncode({
          'id': 'density-agent',
          'name': 'Density agent',
          'model': 'provider/model',
          'tools': [
            {'name': 'lookup', 'type': 'http', 'description': 'Find an order'},
          ],
        }),
      );
      addTearDown(controller.dispose);
      final original = controller.text;

      await tester.view.setPhysicalSize(const Size(1400, 1000));
      await tester.view.setDevicePixelRatio(1);
      addTearDown(tester.view.resetPhysicalSize);
      addTearDown(tester.view.resetDevicePixelRatio);

      await tester.pumpWidget(
        MaterialApp(
          home: Scaffold(
            body: SizedBox(
              width: 1300,
              height: 900,
              child: AgentCanvas(
                controller: controller,
                toolCatalog: Future.value(const []),
                skillCatalog: Future.value(const []),
                onAddTool: (_) {},
                onRemoveTool: (_) {},
                onUpdateTool: (_, __, ___, ____) {},
                onUpdateToolConfig: (_, __) {},
                onUpdateAgent: ({
                  required name,
                  required role,
                  required tone,
                  required language,
                  required boundaries,
                  required systemPrompt,
                  required inputTemplate,
                }) {},
                onUpdateModel: (_) {},
                onUpdateRuntime: ({
                  required maxSteps,
                  required timeoutSeconds,
                }) {},
                onUpdateGuardrails: ({
                  required maxOutputChars,
                  required redact,
                  required blockedTerms,
                }) {},
                mcpServers: null,
                onUpdateMcpConfig: (_, __) {},
                onAddSkill: (_) {},
                onRemoveSkill: (_) {},
              ),
            ),
          ),
        ),
      );
      await tester.pumpAndSettle();

      expect(find.text('lookup'), findsOneWidget);
      expect(find.text('Find an order'), findsOneWidget);
      expect(find.text('Needs setup'), findsOneWidget);

      await tester.tap(find.byTooltip('Canvas options'));
      await tester.pumpAndSettle();
      await tester.tap(find.text('Use compact blocks'));
      await tester.pumpAndSettle();

      expect(find.text('lookup'), findsOneWidget);
      expect(find.text('Find an order'), findsOneWidget);
      expect(find.text('Needs setup'), findsOneWidget);
      expect(controller.text, original);

      await tester.tap(find.byTooltip('Canvas options'));
      await tester.pumpAndSettle();
      await tester.tap(find.text('Use comfortable blocks'));
      await tester.pumpAndSettle();
      expect(find.text('Find an order'), findsOneWidget);
      expect(controller.text, original);
    },
  );

  testWidgets('uses compact tabs for canvas, configuration and catalog', (
    tester,
  ) async {
    final controller = TextEditingController(
      text: jsonEncode({'id': 'compact-agent', 'name': 'Compact agent'}),
    );
    addTearDown(controller.dispose);

    await tester.view.setPhysicalSize(const Size(640, 900));
    await tester.view.setDevicePixelRatio(1);
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);

    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: SizedBox(
            width: 600,
            height: 820,
            child: AgentCanvas(
              controller: controller,
              toolCatalog: Future.value(const []),
              skillCatalog: Future.value(const []),
              onAddTool: (_) {},
              onRemoveTool: (_) {},
              onUpdateTool: (_, __, ___, ____) {},
              onUpdateToolConfig: (_, __) {},
              onUpdateAgent: ({
                required name,
                required role,
                required tone,
                required language,
                required boundaries,
                required systemPrompt,
                required inputTemplate,
              }) {},
              onUpdateModel: (_) {},
              onUpdateRuntime: ({
                required maxSteps,
                required timeoutSeconds,
              }) {},
              onUpdateGuardrails: ({
                required maxOutputChars,
                required redact,
                required blockedTerms,
              }) {},
              mcpServers: null,
              onUpdateMcpConfig: (_, __) {},
              onAddSkill: (_) {},
              onRemoveSkill: (_) {},
            ),
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('Canvas'), findsOneWidget);
    expect(find.text('Configure'), findsOneWidget);
    expect(find.text('Catalog'), findsOneWidget);
    expect(find.text('Needs setup'), findsOneWidget);
    expect(find.text('Optional'), findsNWidgets(2));

    await tester.tap(find.text('Catalog'));
    await tester.pumpAndSettle();
    expect(find.text('Capability catalog'), findsOneWidget);

    await tester.tap(find.text('Configure'));
    await tester.pumpAndSettle();
    expect(find.text('Select a block'), findsOneWidget);
  });

  testWidgets(
    'drops catalog tools and skills onto the canvas through add callbacks',
    (tester) async {
      final controller = TextEditingController(
        text: jsonEncode({'id': 'drag-agent', 'name': 'Drag agent'}),
      );
      addTearDown(controller.dispose);
      final addedTools = <String>[];
      final addedSkills = <String>[];

      await tester.view.setPhysicalSize(const Size(1400, 1000));
      await tester.view.setDevicePixelRatio(1);
      addTearDown(tester.view.resetPhysicalSize);
      addTearDown(tester.view.resetDevicePixelRatio);

      await tester.pumpWidget(
        MaterialApp(
          home: Scaffold(
            body: SizedBox(
              width: 1300,
              height: 900,
              child: AgentCanvas(
                controller: controller,
                toolCatalog: Future.value(const [
                  AgentToolCatalogItem(
                    type: 'http',
                    label: 'HTTP request',
                    description: 'Call an endpoint',
                    category: 'Network',
                    source: 'built-in',
                  ),
                ]),
                skillCatalog: Future.value(const ['research']),
                onAddTool: addedTools.add,
                onRemoveTool: (_) {},
                onUpdateTool: (_, __, ___, ____) {},
                onUpdateToolConfig: (_, __) {},
                onUpdateAgent: ({
                  required name,
                  required role,
                  required tone,
                  required language,
                  required boundaries,
                  required systemPrompt,
                  required inputTemplate,
                }) {},
                onUpdateModel: (_) {},
                onUpdateRuntime: ({
                  required maxSteps,
                  required timeoutSeconds,
                }) {},
                onUpdateGuardrails: ({
                  required maxOutputChars,
                  required redact,
                  required blockedTerms,
                }) {},
                mcpServers: null,
                onUpdateMcpConfig: (_, __) {},
                onAddSkill: addedSkills.add,
                onRemoveSkill: (_) {},
              ),
            ),
          ),
        ),
      );
      await tester.pumpAndSettle();

      await tester.tap(find.byKey(const ValueKey('blueprint-tool-catalog')));
      await tester.pumpAndSettle();
      final dropTarget = find.byKey(
        const ValueKey('agent-blueprint-canvas-drop-target'),
      );
      await tester.dragFrom(
        tester.getCenter(
          find.byKey(const ValueKey('blueprint-drag-tool-http')),
        ),
        tester.getCenter(dropTarget),
      );
      await tester.pumpAndSettle();
      expect(addedTools, ['http']);

      await tester.ensureVisible(
        find.byKey(const ValueKey('blueprint-skill-catalog')),
      );
      await tester.tap(find.byKey(const ValueKey('blueprint-skill-catalog')));
      await tester.pumpAndSettle();
      await tester.ensureVisible(
        find.byKey(const ValueKey('blueprint-drag-skill-research')),
      );
      await tester.dragFrom(
        tester.getCenter(
          find.byKey(const ValueKey('blueprint-drag-skill-research')),
        ),
        tester.getCenter(dropTarget),
      );
      await tester.pumpAndSettle();
      expect(addedSkills, ['research']);
      expect(jsonDecode(controller.text), {
        'id': 'drag-agent',
        'name': 'Drag agent',
      });
    },
  );

  testWidgets(
    'preserves manual positions and places newly added blocks without overlap',
    (tester) async {
      final initialDocument = <String, dynamic>{
        'id': 'layout-agent',
        'name': 'Layout agent',
        'model': 'provider/model',
      };
      final controller = TextEditingController(
        text: jsonEncode(initialDocument),
      );
      addTearDown(controller.dispose);
      final addedTools = <String>[];

      await tester.view.setPhysicalSize(const Size(1400, 1000));
      await tester.view.setDevicePixelRatio(1);
      addTearDown(tester.view.resetPhysicalSize);
      addTearDown(tester.view.resetDevicePixelRatio);

      await tester.pumpWidget(
        MaterialApp(
          home: Scaffold(
            body: SizedBox(
              width: 1300,
              height: 900,
              child: AgentCanvas(
                controller: controller,
                toolCatalog: Future.value(const [
                  AgentToolCatalogItem(
                    type: 'http',
                    label: 'HTTP request',
                    description: 'Call an endpoint',
                    category: 'Network',
                    source: 'built-in',
                  ),
                ]),
                skillCatalog: Future.value(const []),
                onAddTool: (type) {
                  addedTools.add(type);
                  final next = Map<String, dynamic>.from(initialDocument);
                  next['tools'] = [
                    {
                      'name': 'lookup',
                      'type': type,
                      'description': 'Find a record',
                    },
                  ];
                  controller.text = jsonEncode(next);
                },
                onRemoveTool: (_) {},
                onUpdateTool: (_, __, ___, ____) {},
                onUpdateToolConfig: (_, __) {},
                onUpdateAgent: ({
                  required name,
                  required role,
                  required tone,
                  required language,
                  required boundaries,
                  required systemPrompt,
                  required inputTemplate,
                }) {},
                onUpdateModel: (_) {},
                onUpdateRuntime: ({
                  required maxSteps,
                  required timeoutSeconds,
                }) {},
                onUpdateGuardrails: ({
                  required maxOutputChars,
                  required redact,
                  required blockedTerms,
                }) {},
                mcpServers: null,
                onUpdateMcpConfig: (_, __) {},
                onAddSkill: (_) {},
                onRemoveSkill: (_) {},
              ),
            ),
          ),
        ),
      );
      await tester.pumpAndSettle();

      final agent = find.text('Layout agent');
      final model = find.text('provider/model');
      final agentBefore = tester.getTopLeft(agent);
      final modelBefore = tester.getTopLeft(model);
      final zoomText = tester.widget<Text>(find.textContaining('%')).data!;
      final zoomScale = int.parse(zoomText.replaceAll('%', '')) / 100;
      await tester.drag(agent, Offset(315 * zoomScale, 138 * zoomScale));
      await tester.pumpAndSettle();
      final agentAfterMove = tester.getTopLeft(agent);
      expect(agentAfterMove.dx, greaterThan(agentBefore.dx));
      expect(agentAfterMove.dy, greaterThan(agentBefore.dy));

      await tester.tap(find.byKey(const ValueKey('blueprint-tool-catalog')));
      await tester.pumpAndSettle();
      await tester.tap(find.byKey(const ValueKey('blueprint-add-tool-http')));
      await tester.pumpAndSettle();

      expect(addedTools, ['http']);
      expect(tester.getTopLeft(agent), agentAfterMove);
      expect(tester.getTopLeft(model), modelBefore);
      final newTool = find.text('lookup').last;
      expect(tester.getRect(newTool).overlaps(tester.getRect(agent)), isFalse);
      expect(tester.getRect(newTool).overlaps(tester.getRect(model)), isFalse);
      expect(
        tester.getTopLeft(newTool).dy,
        greaterThanOrEqualTo(tester.getRect(agent).bottom + 8),
      );
      expect(jsonDecode(controller.text)['tools'], [
        {'name': 'lookup', 'type': 'http', 'description': 'Find a record'},
      ]);
    },
  );

  testWidgets(
    'retains a surviving tool position when removal shifts its source index',
    (tester) async {
      final initialDocument = <String, dynamic>{
        'id': 'reindex-agent',
        'name': 'Reindex agent',
        'tools': [
          {'name': 'First', 'type': 'http', 'description': 'First tool'},
          {'name': 'Second', 'type': 'http', 'description': 'Second tool'},
        ],
      };
      final controller = TextEditingController(
        text: jsonEncode(initialDocument),
      );
      addTearDown(controller.dispose);

      await tester.view.setPhysicalSize(const Size(1400, 1000));
      await tester.view.setDevicePixelRatio(1);
      addTearDown(tester.view.resetPhysicalSize);
      addTearDown(tester.view.resetDevicePixelRatio);

      await tester.pumpWidget(
        MaterialApp(
          home: Scaffold(
            body: SizedBox(
              width: 1300,
              height: 900,
              child: AgentCanvas(
                controller: controller,
                toolCatalog: Future.value(const []),
                skillCatalog: Future.value(const []),
                onAddTool: (_) {},
                onRemoveTool: (index) {
                  final next = Map<String, dynamic>.from(initialDocument);
                  final tools = List<Map<String, dynamic>>.from(
                    initialDocument['tools'] as List,
                  );
                  tools.removeAt(index);
                  next['tools'] = tools;
                  controller.text = jsonEncode(next);
                },
                onUpdateTool: (_, __, ___, ____) {},
                onUpdateToolConfig: (_, __) {},
                onUpdateAgent: ({
                  required name,
                  required role,
                  required tone,
                  required language,
                  required boundaries,
                  required systemPrompt,
                  required inputTemplate,
                }) {},
                onUpdateModel: (_) {},
                onUpdateRuntime: ({
                  required maxSteps,
                  required timeoutSeconds,
                }) {},
                onUpdateGuardrails: ({
                  required maxOutputChars,
                  required redact,
                  required blockedTerms,
                }) {},
                mcpServers: null,
                onUpdateMcpConfig: (_, __) {},
                onAddSkill: (_) {},
                onRemoveSkill: (_) {},
              ),
            ),
          ),
        ),
      );
      await tester.pumpAndSettle();

      final secondBlock = find.text('Second').last;
      final zoomText = tester.widget<Text>(find.textContaining('%')).data!;
      final zoomScale = int.parse(zoomText.replaceAll('%', '')) / 100;
      await tester.drag(secondBlock, Offset(40 * zoomScale, 100 * zoomScale));
      await tester.pumpAndSettle();
      final positionAfterMove = tester.getTopLeft(find.text('Second').last);

      await tester.tap(find.byKey(const ValueKey('blueprint-tool-catalog')));
      await tester.pumpAndSettle();
      await tester.tap(find.byTooltip('Remove First'));
      await tester.pumpAndSettle();

      expect(jsonDecode(controller.text)['tools'], [
        {'name': 'Second', 'type': 'http', 'description': 'Second tool'},
      ]);
      expect(tester.getTopLeft(find.text('Second').last), positionAfterMove);
    },
  );
}
