import 'package:flutter/services.dart';
import 'package:flutter/widgets.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:wds/wds.dart';
import 'package:wy_core/wy_core.dart';

import 'package:wayang_studio/features/runs/execute_run_provider.dart';
import 'package:wayang_studio/features/projects/provider/project_provider.dart';
import 'package:wayang_studio/features/shell/app_shell.dart';
import 'package:wayang_studio/features/studio/studio_modes.dart';
import 'package:wayang_studio/features/studio/studio_provider.dart';
import 'package:wayang_studio/providers/navigation_provider.dart';
import 'package:wayang_studio/providers/sidebar_provider.dart';

Future<ProviderContainer> _pumpAppShell(
  WidgetTester tester, {
  required double width,
  String selectedKey = 'settings',
  bool sidebarExpanded = false,
}) async {
  tester.view.physicalSize = Size(width, 900);
  tester.view.devicePixelRatio = 1;
  addTearDown(tester.view.resetPhysicalSize);
  addTearDown(tester.view.resetDevicePixelRatio);

  final container = ProviderContainer(
    overrides: [
      executesProvider.overrideWith((ref) async => true),
      projectsProvider.overrideWith((ref) async => const []),
      studioModeProvider.overrideWith((ref) => StudioMode.all),
      selectedNavKeyProvider.overrideWith((ref) => selectedKey),
      sidebarExpandedProvider.overrideWith((ref) => sidebarExpanded),
    ],
  );
  addTearDown(container.dispose);

  await tester.pumpWidget(
    UncontrolledProviderScope(
      container: container,
      child: MaterialApp(
        theme: AppTheme.light(),
        home: const AppShell(),
      ),
    ),
  );
  await tester.pumpAndSettle();
  return container;
}

void main() {
  group('AppShell responsive composition', () {
    testWidgets('desktop shows the rail and toggles its expanded state',
        (tester) async {
      final container = await _pumpAppShell(tester, width: 1440);

      expect(find.byType(WdsNavigationRail), findsOneWidget);
      expect(find.byType(WdsCompactNavigationBar), findsNothing);
      expect(find.byTooltip('Expand sidebar'), findsOneWidget);
      expect(container.read(sidebarExpandedProvider), isFalse);

      await tester.tap(find.byTooltip('Expand sidebar'));
      await tester.pumpAndSettle();

      expect(container.read(sidebarExpandedProvider), isTrue);
      expect(find.byTooltip('Collapse sidebar'), findsOneWidget);

      await tester.tap(find.byTooltip('Collapse sidebar'));
      await tester.pumpAndSettle();

      expect(container.read(sidebarExpandedProvider), isFalse);
      expect(find.byTooltip('Expand sidebar'), findsOneWidget);
    });

    testWidgets('narrow top bar condenses secondary actions', (tester) async {
      await _pumpAppShell(tester, width: 750);

      expect(find.byTooltip('All sections'), findsOneWidget);
      expect(find.byTooltip('Change workspace mode'), findsOneWidget);
      expect(
        find.byTooltip('Project scope: All projects. Change project scope'),
        findsOneWidget,
      );
      expect(find.byTooltip('Go to… (Ctrl/Cmd+K)'), findsOneWidget);
      expect(find.byTooltip('More options'), findsOneWidget);
      expect(find.byTooltip('Send feedback'), findsNothing);
      expect(find.byTooltip('Toggle theme'), findsNothing);
      expect(tester.takeException(), isNull);

      await tester.tap(find.byTooltip('More options'));
      await tester.pumpAndSettle();
      expect(find.text('Send feedback'), findsOneWidget);
      expect(find.text('Switch to dark theme'), findsOneWidget);
    });

    testWidgets('More options supports keyboard dismissal and reactivation',
        (tester) async {
      await _pumpAppShell(tester, width: 750);

      final trigger = find.byTooltip('More options');
      expect(trigger, findsOneWidget);

      // Open the menu, then verify Escape dismisses it and restores focus to
      // the invoking control so keyboard users can reopen it without tabbing
      // through the entire toolbar again.
      await tester.tap(trigger);
      await tester.pumpAndSettle();
      expect(find.text('Send feedback'), findsOneWidget);

      await tester.sendKeyEvent(LogicalKeyboardKey.escape);
      await tester.pumpAndSettle();
      expect(find.text('Send feedback'), findsNothing);

      await tester.sendKeyEvent(LogicalKeyboardKey.enter);
      await tester.pumpAndSettle();
      expect(find.text('Send feedback'), findsOneWidget);
      expect(find.text('Switch to dark theme'), findsOneWidget);
    });

    testWidgets('top bar Tab order follows visible control order',
        (tester) async {
      await _pumpAppShell(tester, width: 750);

      final modePicker = find.byTooltip('Change workspace mode');
      final projectScope =
          find.byTooltip('Project scope: All projects. Change project scope');
      final goTo = find.byTooltip('Go to… (Ctrl/Cmd+K)');
      final moreOptions = find.byTooltip('More options');

      // Start from the first top-bar control, then walk the remaining controls
      // using the keyboard. This deliberately tests the visible toolbar
      // sequence rather than depending on the number of navigation-rail tabs.
      await tester.tap(modePicker);
      await tester.pumpAndSettle();
      await tester.sendKeyEvent(LogicalKeyboardKey.escape);
      await tester.pumpAndSettle();

      Future<void> expectFocusWithin(Finder target) async {
        final targetElement = tester.element(target);
        final focusedContext = FocusManager.instance.primaryFocus?.context;
        final focusedElement =
            focusedContext is Element ? focusedContext : null;
        var focusIsWithinTarget = identical(focusedElement, targetElement);
        focusedElement?.visitAncestorElements((ancestor) {
          if (identical(ancestor, targetElement)) {
            focusIsWithinTarget = true;
            return false;
          }
          return true;
        });
        expect(
          focusIsWithinTarget,
          isTrue,
          reason: 'Expected keyboard focus within ${target.description}',
        );
      }

      await expectFocusWithin(modePicker);

      await tester.sendKeyEvent(LogicalKeyboardKey.tab);
      await tester.pumpAndSettle();
      await expectFocusWithin(projectScope);

      await tester.sendKeyEvent(LogicalKeyboardKey.tab);
      await tester.pumpAndSettle();
      await expectFocusWithin(goTo);

      await tester.sendKeyEvent(LogicalKeyboardKey.tab);
      await tester.pumpAndSettle();
      await expectFocusWithin(moreOptions);
    });


    testWidgets('desktop top bar Tab order includes standalone actions',
        (tester) async {
      await _pumpAppShell(tester, width: 1440);

      final sidebarToggle = find.byTooltip('Expand sidebar');
      final modePicker = find.byTooltip('Change workspace mode');
      final projectScope =
          find.byKey(const ValueKey('workspace-project-switcher'));
      final goTo = find.byTooltip('Go to… (Ctrl/Cmd+K)');
      final feedback = find.byTooltip('Send feedback');
      final theme = find.byTooltip('Toggle theme');

      Future<void> expectFocusWithin(Finder target) async {
        final targetElement = tester.element(target);
        final focusedContext = FocusManager.instance.primaryFocus?.context;
        final focusedElement =
            focusedContext is Element ? focusedContext : null;
        var focusIsWithinTarget = identical(focusedElement, targetElement);
        focusedElement?.visitAncestorElements((ancestor) {
          if (identical(ancestor, targetElement)) {
            focusIsWithinTarget = true;
            return false;
          }
          return true;
        });
        expect(
          focusIsWithinTarget,
          isTrue,
          reason: 'Expected keyboard focus within ${target.description}',
        );
      }

      // The desktop-only sidebar control precedes the workspace controls.
      await tester.tap(sidebarToggle);
      await tester.pumpAndSettle();
      await expectFocusWithin(sidebarToggle);

      for (final target in [
        modePicker,
        projectScope,
        goTo,
        feedback,
        theme,
      ]) {
        await tester.sendKeyEvent(LogicalKeyboardKey.tab);
        await tester.pumpAndSettle();
        await expectFocusWithin(target);
      }
    });

    testWidgets('medium width keeps the rail compact without desktop toggle',
        (tester) async {
      await _pumpAppShell(tester, width: 1024);

      expect(find.byType(WdsNavigationRail), findsOneWidget);
      expect(find.byType(WdsCompactNavigationBar), findsNothing);
      expect(find.byTooltip('Expand sidebar'), findsNothing);
      expect(find.byTooltip('Collapse sidebar'), findsNothing);
      expect(
        find.byKey(const ValueKey('workspace-project-switcher')),
        findsOneWidget,
      );
    });

    testWidgets('compact width replaces the rail with bottom navigation',
        (tester) async {
      await _pumpAppShell(tester, width: 390);

      expect(find.byType(WdsNavigationRail), findsNothing);
      expect(find.byType(WdsCompactNavigationBar), findsOneWidget);
      expect(find.byTooltip('All sections'), findsOneWidget);
      expect(
        find.byKey(const ValueKey('workspace-project-switcher')),
        findsOneWidget,
      );
    });

    testWidgets('compact All sections selection updates the active tab',
        (tester) async {
      final container = await _pumpAppShell(tester, width: 390);

      await tester.tap(find.byTooltip('All sections'));
      await tester.pumpAndSettle();
      expect(find.text('Projects'), findsOneWidget);

      await tester.tap(find.text('Projects'));
      await tester.pumpAndSettle();

      expect(container.read(selectedNavKeyProvider), 'projects');
      expect(find.byType(WdsCompactNavigationBar), findsOneWidget);
      expect(find.text('Projects'), findsWidgets);
    });
  });

  group('AppShell Go to keyboard shortcuts', () {
    Future<void> expectPaletteFor(
      WidgetTester tester,
      LogicalKeyboardKey modifier,
    ) async {
      await tester.sendKeyDownEvent(modifier);
      await tester.sendKeyEvent(LogicalKeyboardKey.keyK);
      await tester.sendKeyUpEvent(modifier);
      await tester.pumpAndSettle();

      expect(find.text('Go to'), findsOneWidget);
    }

    testWidgets('Control+K opens the Go to palette', (tester) async {
      await _pumpAppShell(tester, width: 1024);
      await expectPaletteFor(tester, LogicalKeyboardKey.controlLeft);
    });

    testWidgets('Meta+K opens the Go to palette', (tester) async {
      await _pumpAppShell(tester, width: 1440);
      await expectPaletteFor(tester, LogicalKeyboardKey.metaLeft);
    });
  });
}
