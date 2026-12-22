import 'package:material_ui/material_ui.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wds/wds.dart';

void main() {
  testWidgets('navigation rail exposes a labelled navigation landmark',
      (tester) async {
    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: SizedBox(
            height: 800,
            child: WdsNavigationRail(
              sectionLabel: 'Wayang Studio',
              items: const [
                WdsNavigationItem(
                  key: 'agents',
                  label: 'Agents',
                  icon: Icons.smart_toy_outlined,
                  group: 'Build',
                ),
              ],
              selectedKey: 'agents',
              onSelected: (_) {},
            ),
          ),
        ),
      ),
    );

    expect(find.bySemanticsLabel('Wayang Studio'), findsOneWidget);
    expect(find.bySemanticsLabel('Agents'), findsOneWidget);
  });

  testWidgets('collapsed navigation supports keyboard activation',
      (tester) async {
    String? selected;
    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: SizedBox(
            height: 800,
            child: WdsNavigationRail(
              extended: false,
              items: const [
                WdsNavigationItem(
                  key: 'agents',
                  label: 'Agents',
                  icon: Icons.smart_toy_outlined,
                  group: 'Build',
                ),
              ],
              selectedKey: 'other',
              onSelected: (key) => selected = key,
            ),
          ),
        ),
      ),
    );

    final railItem = find.byType(InkWell).first;
    Focus.of(tester.element(railItem)).requestFocus();
    await tester.pump();
    await tester.sendKeyEvent(LogicalKeyboardKey.enter);
    await tester.pump();

    expect(selected, 'agents');
  });

  testWidgets('expanded navigation displays grouped section headings',
      (tester) async {
    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: SizedBox(
            height: 800,
            child: WdsNavigationRail(
              items: const [
                WdsNavigationItem(
                  key: 'overview',
                  label: 'Overview',
                  icon: Icons.home_outlined,
                  group: 'Workspace',
                ),
                WdsNavigationItem(
                  key: 'agents',
                  label: 'Agents',
                  icon: Icons.smart_toy_outlined,
                  group: 'Build',
                ),
                WdsNavigationItem(
                  key: 'mcp',
                  label: 'MCP servers',
                  icon: Icons.hub_outlined,
                  group: 'Connect',
                ),
              ],
              selectedKey: 'overview',
              onSelected: (_) {},
            ),
          ),
        ),
      ),
    );

    expect(find.text('Wayang'), findsOneWidget);
    expect(find.text('WORKSPACE'), findsOneWidget);
    expect(find.text('BUILD'), findsOneWidget);
    expect(find.text('CONNECT'), findsOneWidget);
    expect(find.text('Agents'), findsOneWidget);
    expect(find.text('MCP servers'), findsOneWidget);
  });

  testWidgets(
      'collapsed navigation hides group headings but keeps destination tooltips',
      (tester) async {
    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: SizedBox(
            height: 800,
            child: WdsNavigationRail(
              extended: false,
              items: const [
                WdsNavigationItem(
                  key: 'agents',
                  label: 'Agents',
                  icon: Icons.smart_toy_outlined,
                  group: 'Build',
                ),
              ],
              selectedKey: 'agents',
              onSelected: (_) {},
            ),
          ),
        ),
      ),
    );

    expect(find.text('BUILD'), findsNothing);
    expect(find.byTooltip('Agents'), findsOneWidget);
  });
}
