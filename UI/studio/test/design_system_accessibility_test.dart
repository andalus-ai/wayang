import 'package:material_ui/material_ui.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wayang_studio/design_system/wds.dart';

void main() {
  group('WDS accessibility and theme contracts', () {
    const items = [
      WdsNavigationItem(key: 'home', label: 'Home', icon: Icons.home_outlined),
      WdsNavigationItem(key: 'runs', label: 'Runs', icon: Icons.play_arrow),
    ];

    testWidgets('navigation rail exposes selected state and label to semantics',
        (tester) async {
      await tester.pumpWidget(MaterialApp(
        theme: ThemeData(useMaterial3: true),
        home: Scaffold(
          body: Row(
            children: [
              WdsNavigationRail(
                items: items,
                selectedKey: 'home',
                onSelected: (_) {},
              ),
              const Expanded(child: SizedBox()),
            ],
          ),
        ),
      ));

      final semantics = tester.getSemantics(find.text('Home').first);
      expect(semantics.label, contains('Home'));
      expect(semantics, containsSemantics(isButton: true, isSelected: true));
    });

    testWidgets('compact navigation safely handles an empty destination set',
        (tester) async {
      await tester.pumpWidget(MaterialApp(
        home: Scaffold(
          bottomNavigationBar: WdsCompactNavigationBar(
            items: const [],
            selectedKey: 'missing',
            onSelected: (_) {},
          ),
        ),
      ));

      expect(tester.takeException(), isNull);
      expect(find.byType(NavigationBar), findsNothing);
    });

    testWidgets('navigation rail uses the active light color scheme',
        (tester) async {
      const surface = Color(0xFFFDFBFF);
      await tester.pumpWidget(MaterialApp(
        theme: ThemeData(
          useMaterial3: true,
          colorScheme: const ColorScheme.light(surface: surface),
        ),
        home: Scaffold(
          body: WdsNavigationRail(
            items: items,
            selectedKey: 'home',
            onSelected: (_) {},
          ),
        ),
      ));

      final railContainer = tester.widget<Container>(
        find
            .ancestor(
              of: find.byType(ListView),
              matching: find.byType(Container),
            )
            .first,
      );
      expect((railContainer.decoration as BoxDecoration).color, surface);
      expect(tester.takeException(), isNull);
    });

    testWidgets(
        'buttons expose labels and enabled state to assistive technology',
        (tester) async {
      await tester.pumpWidget(MaterialApp(
        home: Scaffold(
          body: Column(
            children: [
              WdsButton(label: 'Save workflow', onPressed: () {}),
              WdsButton(
                  label: 'Saving workflow', isLoading: true, onPressed: () {}),
            ],
          ),
        ),
      ));

      expect(
        tester.getSemantics(find.byType(FilledButton).first),
        containsSemantics(
            isButton: true, isEnabled: true, label: 'Save workflow'),
      );
      expect(
        tester.getSemantics(find.byType(FilledButton).last),
        containsSemantics(
            isButton: true, isEnabled: false, label: 'Saving workflow'),
      );
    });

    testWidgets('icon actions expose their tooltip as an accessible name',
        (tester) async {
      await tester.pumpWidget(MaterialApp(
        home: Scaffold(
          body: WdsIconButton(
            icon: Icons.tune,
            tooltip: 'Open inspector',
            onPressed: () {},
          ),
        ),
      ));

      expect(
        tester.getSemantics(find.byType(IconButton)),
        containsSemantics(isButton: true, tooltip: 'Open inspector'),
      );
    });

    testWidgets('primary WDS button can be activated with the keyboard',
        (tester) async {
      var activated = false;
      await tester.pumpWidget(MaterialApp(
        home: Scaffold(
          body: FocusTraversalGroup(
            child: WdsButton(
              label: 'Run workflow',
              onPressed: () => activated = true,
            ),
          ),
        ),
      ));

      await tester.sendKeyEvent(LogicalKeyboardKey.tab);
      await tester.pump();
      await tester.sendKeyEvent(LogicalKeyboardKey.enter);
      await tester.pump();

      expect(activated, isTrue);
    });

    testWidgets(
        'page and section headers remain usable at compact width and 200% text scale',
        (tester) async {
      tester.view.physicalSize = const Size(320, 900);
      tester.view.devicePixelRatio = 1;
      addTearDown(tester.view.resetPhysicalSize);
      addTearDown(tester.view.resetDevicePixelRatio);

      await tester.pumpWidget(MaterialApp(
        theme: ThemeData(useMaterial3: true),
        home: MediaQuery(
          data: const MediaQueryData(
              size: Size(320, 900), textScaler: TextScaler.linear(2)),
          child: Scaffold(
            body: SingleChildScrollView(
              padding: const EdgeInsets.all(16),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  WdsPageHeader(
                    title: 'Customer onboarding automation',
                    description:
                        'Design and manage reusable customer onboarding workflows.',
                    actions: [
                      WdsButton(
                          label: 'Create workflow',
                          onPressed: () {},
                          expand: true),
                    ],
                  ),
                  const SizedBox(height: 24),
                  WdsSectionHeader(
                    title: 'Execution history',
                    description: 'Review recent workflow executions.',
                    actions: [
                      WdsButton(
                          label: 'Refresh history',
                          onPressed: () {},
                          expand: true),
                    ],
                  ),
                ],
              ),
            ),
          ),
        ),
      ));

      expect(find.text('Customer onboarding automation'), findsOneWidget);
      expect(find.text('Execution history'), findsOneWidget);
      expect(tester.takeException(), isNull);
    });

    testWidgets(
        'semantic badge tones meet WCAG AA text contrast in light and dark themes',
        (tester) async {
      const tones = WdsBadgeTone.values;
      for (final brightness in [Brightness.light, Brightness.dark]) {
        final theme = ThemeData(
          useMaterial3: true,
          colorScheme: ColorScheme.fromSeed(
            seedColor: Colors.indigo,
            brightness: brightness,
          ),
        );
        await tester.pumpWidget(MaterialApp(
          theme: theme,
          // the second pump switches theme: without this MaterialApp animates from the first one and the badges still use its colours
          themeAnimationDuration: Duration.zero,
          home: Scaffold(
            body: Wrap(
              children: [
                for (final tone in tones)
                  WdsBadge(
                    key: ValueKey('${brightness.name}-${tone.name}'),
                    label: tone.name,
                    tone: tone,
                    icon: Icons.circle,
                  ),
              ],
            ),
          ),
        ));

        for (final tone in tones) {
          final badge = find.byKey(ValueKey('${brightness.name}-${tone.name}'));
          final decoration = tester
              .widget<Container>(
                find
                    .descendant(of: badge, matching: find.byType(Container))
                    .first,
              )
              .decoration! as BoxDecoration;
          final text = tester.widget<Text>(
            find.descendant(of: badge, matching: find.byType(Text)),
          );
          final tintedBackground = Color.alphaBlend(
            decoration.color!,
            theme.colorScheme.surface,
          );
          final foreground = Color.alphaBlend(
            text.style!.color!,
            tintedBackground,
          );
          final lighter = foreground.computeLuminance() >
                  tintedBackground.computeLuminance()
              ? foreground.computeLuminance()
              : tintedBackground.computeLuminance();
          final darker = foreground.computeLuminance() >
                  tintedBackground.computeLuminance()
              ? tintedBackground.computeLuminance()
              : foreground.computeLuminance();
          final contrast = (lighter + 0.05) / (darker + 0.05);

          expect(
            contrast,
            greaterThanOrEqualTo(4.5),
            reason:
                '${tone.name} badge contrast in ${brightness.name} theme was ${contrast.toStringAsFixed(2)}:1',
          );
        }
      }
    });
  });
}
