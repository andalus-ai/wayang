import 'dart:convert';

import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wy_definition/agent_blueprint/agent_canvas.dart';
import 'package:wy_definition/agent_blueprint/agent_catalog_model.dart';

void main() {
  testWidgets(
    'routes Visual Blueprint delegation selection to the host callback',
    (tester) async {
      final controller = TextEditingController(
        text: jsonEncode({
          'id': 'parent-agent',
          'name': 'Parent agent',
          'tools': [
            {
              'name': 'delegate',
              'type': 'agent',
              'config': {'agent': 'old-callee', 'future': 'preserve'},
            },
          ],
        }),
      );
      addTearDown(controller.dispose);
      final changes = <List<Object>>[];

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
                loadSavedAgents: () async => const [
                  AgentSavedAgent(
                    id: 'support-agent',
                    name: 'Support agent',
                    projectName: 'Support project',
                  ),
                ],
                onDelegationChanged: (index, id) => changes.add([index, id]),
              ),
            ),
          ),
        ),
      );
      await tester.pumpAndSettle();

      await tester.tap(find.text('delegate').first);
      await tester.pumpAndSettle();
      await tester.tap(
        find.byKey(const ValueKey('blueprint-delegation-agent-picker')),
      );
      await tester.pumpAndSettle();
      await tester.tap(find.text('Support agent'));
      await tester.pumpAndSettle();

      expect(changes, [
        [0, 'support-agent'],
      ]);
      expect(jsonDecode(controller.text)['tools'][0]['config'], {
        'agent': 'old-callee',
        'future': 'preserve',
      });
    },
  );
}
