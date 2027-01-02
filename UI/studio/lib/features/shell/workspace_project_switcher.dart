import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import 'package:wy_studio_core/providers/navigation_provider.dart';
import '../projects/provider/project_provider.dart';
import '../projects/project_scope_transition.dart';

const _allProjects = '__all_projects__';
const _manageProjects = '__manage_projects__';

/// A project-scope switcher for the application header.
///
/// The project list and selected scope remain owned by the existing providers;
/// this widget only exposes a compact navigation affordance.
class WorkspaceProjectSwitcher extends ConsumerWidget {
  const WorkspaceProjectSwitcher({super.key, this.compact = false});

  final bool compact;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final projects = ref.watch(projectsProvider);
    final activeId = ref.watch(activeProjectIdProvider);

    return projects.when(
      loading: () => _ProjectScopeStatus(
        label: 'Loading projects…',
        icon: Icons.folder_open_outlined,
        compact: compact,
      ),
      error: (_, __) => _ProjectScopeStatus(
        label: 'Projects unavailable',
        icon: Icons.refresh_rounded,
        compact: compact,
        onPressed: () => ref.invalidate(projectsProvider),
      ),
      data: (items) {
        String? activeName;
        for (final project in items) {
          if (project.id == activeId) {
            activeName = project.name;
            break;
          }
        }
        final label = activeName ?? 'All projects';
        return PopupMenuButton<String>(
          tooltip: compact
              ? 'Project scope: $label. Change project scope'
              : 'Change project scope',
          onSelected: (value) async {
            if (value == _allProjects) {
              await changeWorkspaceProjectScope(context, ref, null);
            } else if (value == _manageProjects) {
              ref.read(selectedNavKeyProvider.notifier).state = 'projects';
            } else {
              await changeWorkspaceProjectScope(context, ref, value);
            }
          },
          itemBuilder: (context) => [
            CheckedPopupMenuItem<String>(
              value: _allProjects,
              checked: activeId == null,
              child: const Text('All projects'),
            ),
            if (items.isNotEmpty) const PopupMenuDivider(),
            for (final project in items)
              CheckedPopupMenuItem<String>(
                value: project.id,
                checked: activeId == project.id,
                child: Text(project.name, overflow: TextOverflow.ellipsis),
              ),
            const PopupMenuDivider(),
            const PopupMenuItem<String>(
              value: _manageProjects,
              child: Row(
                children: [
                  Icon(Icons.settings_outlined, size: 18),
                  SizedBox(width: 10),
                  Text('Manage projects'),
                ],
              ),
            ),
          ],
          child: compact
              ? Semantics(
                  key: const ValueKey('workspace-project-switcher'),
                  button: true,
                  label: 'Project scope: $label',
                  child: const Padding(
                    padding: EdgeInsets.all(8),
                    child: Icon(Icons.folder_open_outlined, size: 20),
                  ),
                )
              : Container(
                  key: const ValueKey('workspace-project-switcher'),
                  constraints: const BoxConstraints(minHeight: 36),
                  padding: const EdgeInsets.symmetric(horizontal: 10),
                  decoration: BoxDecoration(
                    border: Border.all(
                        color: Theme.of(context).colorScheme.outlineVariant),
                    borderRadius: BorderRadius.circular(10),
                  ),
                  child: Row(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      const Icon(Icons.folder_open_outlined, size: 17),
                      const SizedBox(width: 8),
                      Flexible(
                          child: Text(label,
                              maxLines: 1, overflow: TextOverflow.ellipsis)),
                      const SizedBox(width: 4),
                      const Icon(Icons.expand_more_rounded, size: 16),
                    ],
                  ),
                ),
        );
      },
    );
  }
}

class _ProjectScopeStatus extends StatelessWidget {
  const _ProjectScopeStatus({
    required this.label,
    required this.icon,
    required this.compact,
    this.onPressed,
  });

  final String label;
  final IconData icon;
  final bool compact;
  final VoidCallback? onPressed;

  @override
  Widget build(BuildContext context) {
    if (compact) {
      return IconButton(
        tooltip: label,
        onPressed: onPressed,
        icon: Icon(icon, size: 20),
      );
    }
    return OutlinedButton.icon(
      onPressed: onPressed,
      icon: Icon(icon, size: 16),
      label: Text(label, maxLines: 1, overflow: TextOverflow.ellipsis),
    );
  }
}
