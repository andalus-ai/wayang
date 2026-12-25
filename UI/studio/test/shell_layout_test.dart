import 'package:flutter_test/flutter_test.dart';
import 'package:wayang_studio/features/shell/shell_layout.dart';
import 'package:wayang_studio/features/studio/studio_modes.dart';

void main() {
  group('Studio shell responsive policy', () {
    test('desktop, medium and compact viewport boundaries stay explicit', () {
      expect(StudioShellLayout.isCompact(390), isTrue);
      expect(StudioShellLayout.isCompact(679), isTrue);
      expect(StudioShellLayout.isCompact(819), isTrue);
      expect(StudioShellLayout.isCompact(820), isFalse);
      expect(StudioShellLayout.isCompact(1024), isFalse);
      expect(StudioShellLayout.isCompact(1440), isFalse);
    });

    test('project context is visible from the medium top-bar breakpoint', () {
      expect(StudioShellLayout.showsProjectSwitcher(479), isFalse);
      expect(StudioShellLayout.showsProjectSwitcher(679), isFalse);
      expect(StudioShellLayout.showsProjectSwitcher(680), isTrue);
      expect(StudioShellLayout.showsProjectSwitcher(820), isTrue);
    });

    test('dense top bar uses compact mode and overflow controls below 480px',
        () {
      expect(StudioShellLayout.usesCompactModePicker(320), isTrue);
      expect(StudioShellLayout.usesCompactModePicker(479), isTrue);
      expect(StudioShellLayout.usesCompactModePicker(480), isFalse);
      expect(StudioShellLayout.usesCompactModePicker(819), isFalse);
    });

    test('only wide desktop can show the sidebar toggle and extended rail',
        () {
      for (final width in [320.0, 680.0, 819.0, 820.0, 1199.0]) {
        expect(StudioShellLayout.showsSidebarToggle(width), isFalse);
        expect(StudioShellLayout.extendsNavigationRail(width, true), isFalse);
      }

      expect(StudioShellLayout.showsSidebarToggle(1200), isTrue);
      expect(StudioShellLayout.extendsNavigationRail(1200, true), isTrue);
      expect(StudioShellLayout.extendsNavigationRail(1200, false), isFalse);
    });
  });

  group('Studio shell navigation projection', () {
    test('built-in destinations follow the selected mode', () {
      expect(
        shouldShowStudioNavigationEntry(
          mode: StudioMode.agent,
          executes: true,
          key: 'agents',
          pluginContributed: false,
        ),
        isTrue,
      );
      expect(
        shouldShowStudioNavigationEntry(
          mode: StudioMode.agent,
          executes: true,
          key: 'bpmn',
          pluginContributed: false,
        ),
        isFalse,
      );
      expect(
        shouldShowStudioNavigationEntry(
          mode: StudioMode.process,
          executes: true,
          key: 'dmn',
          pluginContributed: false,
        ),
        isTrue,
      );
    });

    test('mode-specific plugin contributions remain visible', () {
      expect(
        shouldShowStudioNavigationEntry(
          mode: StudioMode.process,
          executes: true,
          key: 'third-party-process-inspector',
          pluginContributed: true,
        ),
        isTrue,
      );
      expect(
        shouldShowStudioNavigationEntry(
          mode: StudioMode.process,
          executes: true,
          key: 'third-party-agent-inspector',
          pluginContributed: false,
        ),
        isFalse,
      );
    });

    test('execution destinations remain hidden without execution capability',
        () {
      for (final key in ['runs', 'tasks']) {
        expect(
          shouldShowStudioNavigationEntry(
            mode: StudioMode.all,
            executes: false,
            key: key,
            pluginContributed: true,
          ),
          isFalse,
          reason: key,
        );
      }

      expect(
        shouldShowStudioNavigationEntry(
          mode: StudioMode.all,
          executes: false,
          key: 'projects',
          pluginContributed: false,
        ),
        isTrue,
      );
    });


    test('active all-sections destination replaces the mode primary tab', () {
      expect(
        compactNavigationKeys(
          StudioMode.agent,
          activeKey: 'components',
          availableKeys: const [
            'dashboard',
            'agents',
            'components',
            'runs',
            'tasks',
            'settings',
          ],
        ),
        ['dashboard', 'components', 'runs', 'tasks', 'settings'],
      );
    });

    test('active standard destinations do not create duplicate tabs', () {
      expect(
        compactNavigationKeys(
          StudioMode.process,
          activeKey: 'runs',
          availableKeys: const [
            'dashboard',
            'bpmn',
            'runs',
            'tasks',
            'settings',
          ],
        ),
        ['dashboard', 'runs', 'tasks', 'settings'],
      );
    });

    test('unavailable active destinations fall back to the mode primary tab',
        () {
      expect(
        compactNavigationKeys(
          StudioMode.agent,
          activeKey: 'runs',
          availableKeys: const ['dashboard', 'agents', 'settings'],
        ),
        ['dashboard', 'agents', 'runs', 'tasks', 'settings'],
      );
    });

    test('compact navigation follows each mode primary destination', () {
      expect(compactNavigationKeys(StudioMode.all),
          ['dashboard', 'bpmn', 'runs', 'tasks', 'settings']);
      expect(compactNavigationKeys(StudioMode.agent),
          ['dashboard', 'agents', 'runs', 'tasks', 'settings']);
      expect(compactNavigationKeys(StudioMode.process),
          ['dashboard', 'bpmn', 'runs', 'tasks', 'settings']);
      expect(compactNavigationKeys(StudioMode.integration),
          ['dashboard', 'pipelines', 'runs', 'tasks', 'settings']);
    });
  });
}
