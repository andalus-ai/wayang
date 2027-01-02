import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:wy_core/wy_core.dart';
import 'package:wy_studio_core/providers/settings_provider.dart';
import 'package:wy_studio_core/providers/run_provider.dart';

import 'package:wy_feedback_plugin/feedback/feedback_dialog.dart';
import 'package:wy_feedback_plugin/feedback/feedback_screen.dart';
import 'shell_layout.dart';
import 'mode_picker.dart';
import 'workspace_project_switcher.dart';
import 'studio_navigation.dart';

class StudioTopBar extends ConsumerWidget {
  const StudioTopBar({
    required this.title,
    required this.selectedKey,
    required this.onGoTo,
    required this.compact,
    required this.sidebarExpanded,
    required this.navigationItems,
    required this.onNavigate,
    required this.onToggleSidebar,
  });
  final String title;
  final String selectedKey;
  final VoidCallback onGoTo;
  final bool compact;
  final bool sidebarExpanded;
  final List<StudioNavigationItem> navigationItems;
  final ValueChanged<String> onNavigate;
  final VoidCallback onToggleSidebar;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final themeMode = ref.watch(themeModeProvider);

    return LayoutBuilder(
      builder: (context, constraints) {
        // The rail consumes part of the viewport on tablet-sized desktop
        // layouts. Base density on the actual toolbar width, not the window.
        final dense = constraints.maxWidth < 760;
        final compactModePicker = dense ||
            StudioShellLayout.usesCompactModePicker(
              MediaQuery.sizeOf(context).width,
            );
        final compactProjectSwitcher = dense ||
            !StudioShellLayout.showsProjectSwitcher(
              MediaQuery.sizeOf(context).width,
            );

        return Container(
          height: 58,
          padding: EdgeInsets.symmetric(horizontal: dense ? 8 : 20),
          decoration: BoxDecoration(
            border: Border(
              bottom: BorderSide(
                color: Theme.of(context).colorScheme.outlineVariant,
              ),
            ),
          ),
          child: Row(
            children: [
              if (StudioShellLayout.showsSidebarToggle(
                MediaQuery.sizeOf(context).width,
              ))
                IconButton(
                  tooltip:
                      sidebarExpanded ? 'Collapse sidebar' : 'Expand sidebar',
                  icon: Icon(
                    sidebarExpanded
                        ? Icons.menu_open_rounded
                        : Icons.menu_rounded,
                  ),
                  onPressed: onToggleSidebar,
                ),
              if (compact)
                PopupMenuButton<String>(
                  tooltip: 'All sections',
                  icon: const Icon(Icons.menu_rounded),
                  onSelected: onNavigate,
                  itemBuilder: (context) => [
                    for (final item in navigationItems)
                      PopupMenuItem<String>(
                        value: item.key,
                        child: Semantics(
                          selected: item.key == selectedKey,
                          child: Row(
                            children: [
                              Icon(item.icon, size: 18),
                              const SizedBox(width: 12),
                              Expanded(child: Text(item.label)),
                              if (item.key == selectedKey)
                                const Icon(Icons.check_rounded, size: 16),
                            ],
                          ),
                        ),
                      ),
                  ],
                ),
              Flexible(
                child: Text(
                  title,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: Theme.of(context).textTheme.titleMedium,
                ),
              ),
              SizedBox(width: dense ? 4 : 10),
              ModeMenuButton(compact: compactModePicker),
              SizedBox(width: dense ? 4 : 10),
              Flexible(
                child: ConstrainedBox(
                  constraints: BoxConstraints(
                    maxWidth: compactProjectSwitcher ? 48 : 240,
                  ),
                  child: WorkspaceProjectSwitcher(
                    compact: compactProjectSwitcher,
                  ),
                ),
              ),
              const Spacer(),
              IconButton(
                tooltip: 'Go to… (Ctrl/Cmd+K)',
                onPressed: onGoTo,
                icon: const Icon(Icons.search_rounded),
              ),
              if (dense ||
                  StudioShellLayout.usesCompactModePicker(
                    MediaQuery.sizeOf(context).width,
                  ))
                PopupMenuButton<String>(
                  tooltip: 'More options',
                  icon: const Icon(Icons.more_horiz_rounded),
                  onSelected: (value) {
                    if (value == 'feedback') {
                      showFeedbackDialog(
                        context,
                        error: ref.read(lastErrorProvider),
                      );
                    } else if (value == 'theme') {
                      ref.read(themeModeProvider.notifier).state =
                          themeMode == ThemeMode.dark
                              ? ThemeMode.light
                              : ThemeMode.dark;
                    }
                  },
                  itemBuilder: (context) => [
                    const PopupMenuItem(
                      value: 'feedback',
                      child: Text('Send feedback'),
                    ),
                    PopupMenuItem(
                      value: 'theme',
                      child: Text(
                        themeMode == ThemeMode.dark
                            ? 'Switch to light theme'
                            : 'Switch to dark theme',
                      ),
                    ),
                  ],
                )
              else ...[
                Builder(
                  builder: (context) {
                    final caught = ref.watch(lastErrorProvider);
                    return IconButton(
                      tooltip: caught == null
                          ? 'Send feedback'
                          : 'Something went wrong: report it',
                      icon: Icon(
                        caught == null
                            ? Icons.feedback_outlined
                            : Icons.report_problem_rounded,
                        size: 19,
                        color: caught == null ? null : AppColors.danger,
                      ),
                      onPressed: () => showFeedbackDialog(
                        context,
                        error: caught,
                      ),
                    );
                  },
                ),
                IconButton(
                  tooltip: 'Toggle theme',
                  icon: Icon(
                    themeMode == ThemeMode.dark
                        ? Icons.dark_mode_rounded
                        : Icons.light_mode_rounded,
                    size: 19,
                  ),
                  onPressed: () => ref.read(themeModeProvider.notifier).state =
                      themeMode == ThemeMode.dark
                          ? ThemeMode.light
                          : ThemeMode.dark,
                ),
              ],
            ],
          ),
        );
      },
    );
  }
}
