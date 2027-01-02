import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:wy_core/wy_core.dart';
import 'package:wds/wds.dart';

import '../../registry.dart';
import 'package:wy_studio_core/providers/navigation_provider.dart';
import 'package:wy_studio_core/providers/sidebar_provider.dart';
import 'package:wy_studio_core/providers/run_provider.dart';
import 'package:wy_studio_runs/runs/execute_run_provider.dart';
import 'package:wy_studio_core/studio/studio_modes.dart';
import 'package:wy_studio_core/studio/platform.dart';
import 'package:wy_studio_core/studio/studio_provider.dart';
import 'go_to.dart';
import 'studio_page_host.dart';
import 'studio_navigation.dart';
import 'studio_top_bar.dart';
import 'shell_layout.dart';

class AppShell extends ConsumerWidget {
  const AppShell({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final catalog = ref.watch(studioPluginCatalogProvider);
    // Until the answer arrives (or when the server is older) everything is shown; a design-only server hides what it would refuse.
    final executes = ref
        .watch(executesProvider)
        .maybeWhen(data: (v) => v, orElse: () => true);
    final mode = ref.watch(effectiveModeProvider);
    final pluginNavKeys = {
      for (final entry in catalog.navigationEntriesForMode(mode.name))
        entry.key,
    };
    final navItems = buildStudioNavigationItems(catalog, mode)
        .where((n) => shouldShowStudioNavigationEntry(
              mode: mode,
              executes: executes,
              key: n.key,
              pluginContributed: pluginNavKeys.contains(n.key),
            ))
        .toList();
    final selectedKey = ref.watch(selectedNavKeyProvider);
    final selectedIndex = navItems.indexWhere((n) => n.key == selectedKey);
    final effectiveIndex = selectedIndex >= 0 ? selectedIndex : 0;

    final width = MediaQuery.sizeOf(context).width;
    final compact = StudioShellLayout.isCompact(width);
    final sidebarExpanded = ref.watch(sidebarExpandedProvider);
    final extended =
        StudioShellLayout.extendsNavigationRail(width, sidebarExpanded);

    ref.listen<StudioMode?>(studioModeProvider,
        (_, next) => writePreference(studioModePreferenceKey, next?.name));
    ref.listen<bool>(
        sidebarExpandedProvider,
        (_, next) => writePreference(
            sidebarExpandedPreferenceKey, next ? 'true' : 'false'));
    ref.listen<Set<String>>(unsavedEditorsProvider,
        (_, next) => setBrowserCloseGuard(hasUnsaved(next)));
    final goTo = [
      for (final n in navItems)
        GoToEntry(n.key, n.label, n.icon, group: n.group),
    ];
    void openGoTo() => showGoTo(context, ref, goTo);

    return withGoToShortcuts(
      onOpen: openGoTo,
      child: Focus(
        autofocus: true,
        child: Scaffold(
          body: Row(
            children: [
              if (!compact)
                WdsNavigationRail(
                  items: [
                    for (final item in navItems)
                      WdsNavigationItem(
                          key: item.key,
                          label: item.label,
                          icon: item.icon,
                          group: item.group)
                  ],
                  selectedKey: navItems[effectiveIndex].key,
                  extended: extended,
                  sectionLabel: 'Wayang Studio',
                  onSelected: (key) =>
                      ref.read(selectedNavKeyProvider.notifier).state = key,
                )
              else
                const SizedBox.shrink(),
              Expanded(
                child: Column(
                  children: [
                    StudioTopBar(
                      title: navItems[effectiveIndex].label,
                      selectedKey: navItems[effectiveIndex].key,
                      onGoTo: openGoTo,
                      compact: compact,
                      sidebarExpanded: sidebarExpanded,
                      navigationItems: navItems,
                      onNavigate: (key) =>
                          ref.read(selectedNavKeyProvider.notifier).state = key,
                      onToggleSidebar: () => ref
                          .read(sidebarExpandedProvider.notifier)
                          .state = !sidebarExpanded,
                    ),
                    Expanded(
                      child: StudioPageHost(
                        activeKey: navItems[effectiveIndex].key,
                        pages: [
                          for (final item in navItems)
                            StudioShellPage(
                              key: item.key,
                              builder: item.builder,
                            ),
                        ],
                      ),
                    ),
                  ],
                ),
              ),
            ],
          ),
          bottomNavigationBar: compact
              ? WdsCompactNavigationBar(
                  items: [
                    for (final key in compactNavigationKeys(
                      mode,
                      activeKey: navItems[effectiveIndex].key,
                      availableKeys: navItems.map((item) => item.key),
                    ))
                      for (final item
                          in navItems.where((item) => item.key == key))
                        WdsNavigationItem(
                            key: item.key, label: item.label, icon: item.icon),
                  ],
                  selectedKey: navItems[effectiveIndex].key,
                  onSelected: (key) =>
                      ref.read(selectedNavKeyProvider.notifier).state = key,
                )
              : null,
        ),
      ),
    );
  }
}

/// Backward-compatible alias for the compact bottom navigation destinations.
List<String> compactKeys(StudioMode mode) => compactNavigationKeys(mode);

