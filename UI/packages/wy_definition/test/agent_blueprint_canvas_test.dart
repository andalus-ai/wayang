import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:wy_definition/agent_blueprint/agent_blueprint_canvas.dart';

void main() {
  testWidgets('selects and repositions configured blocks without changing JSON', (tester) async {
    final controller = TextEditingController(
      text: jsonEncode({
        'id': 'support',
        'name': 'Support agent',
        'model': 'provider/model',
        'tools': [{'name': 'lookup'}],
        'skills': ['refund-policy'],
      }),
    );
    addTearDown(controller.dispose);
    final original = controller.text;

    await tester.view.setPhysicalSize(const Size(1400, 1000));
    await tester.view.setDevicePixelRatio(1);
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);

    await tester.pumpWidget(MaterialApp(
      home: Scaffold(
        body: SizedBox(
          width: 1300,
          height: 900,
          child: AgentBlueprintCanvas(controller: controller),
        ),
      ),
    ));

    expect(find.text('Agent Blueprint'), findsOneWidget);
    expect(find.text('Support agent'), findsOneWidget);
    expect(find.text('provider/model'), findsOneWidget);
    expect(find.text('1 tool reference'), findsOneWidget);

    await tester.tap(find.text('provider/model'));
    await tester.pumpAndSettle();
    expect(find.text('Move block'), findsOneWidget);

    await tester.drag(find.text('provider/model'), const Offset(30, 24));
    await tester.pumpAndSettle();
    expect(controller.text, original);

    await tester.tap(find.byTooltip('Move right'));
    await tester.pumpAndSettle();
    expect(controller.text, original);
  });
}
