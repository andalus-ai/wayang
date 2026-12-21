import '../studio/studio_modes.dart';

/// Responsive policy for the Studio application shell.
///
/// Keep breakpoint decisions in one host-owned place so the top bar, rail and
/// compact navigation cannot drift apart as the shell evolves.
abstract final class StudioShellLayout {
  static const compactBreakpoint = 820.0;
  static const projectSwitcherBreakpoint = 680.0;
  static const denseTopBarBreakpoint = 480.0;
  static const extendedRailBreakpoint = 1200.0;

  static bool isCompact(double width) => width < compactBreakpoint;

  static bool showsProjectSwitcher(double width) =>
      width >= projectSwitcherBreakpoint;

  static bool usesCompactModePicker(double width) =>
      width < denseTopBarBreakpoint;

  static bool showsSidebarToggle(double width) =>
      width >= extendedRailBreakpoint;

  static bool extendsNavigationRail(double width, bool expanded) =>
      width >= extendedRailBreakpoint && expanded;
}

const _executionNavigationKeys = {'runs', 'tasks'};

/// Applies Studio mode projection and execution capability visibility.
///
/// Plugin destinations are already filtered by the validated catalog for the
/// active mode. A catalog-contributed entry therefore remains visible even
/// when it is not part of the built-in mode key set. Execution destinations
/// still require an execution-capable server.
bool shouldShowStudioNavigationEntry({
  required StudioMode mode,
  required bool executes,
  required String key,
  required bool pluginContributed,
}) =>
    (executes || !_executionNavigationKeys.contains(key)) &&
    (pluginContributed || mode.shows(key));

/// The compact bottom bar keeps the overview, the mode's primary destination,
/// and the three common operational destinations.
List<String> compactNavigationKeys(StudioMode mode) => [
      'dashboard',
      mode.startKey ?? 'bpmn',
      'runs',
      'tasks',
      'settings',
    ];
