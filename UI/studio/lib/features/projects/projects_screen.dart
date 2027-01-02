import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import 'package:wy_schema/wy_schema.dart';
import 'package:wds/wds.dart';
import 'package:wy_studio_core/projects/project_contents.dart';
import 'project_edit.dart';
import 'project_edit_dialog.dart';
import 'project_scope_transition.dart';
import 'provider/project_provider.dart';
import 'package:wy_studio_core/providers/navigation_provider.dart';
import 'package:wy_studio_core/providers/repository_provider.dart';
import 'package:wy_studio_core/studio/studio_provider.dart';

/// Filters projects by all whitespace-separated terms across name, id and description.
List<Project> filterProjects(List<Project> projects, String query) {
  final terms = query
      .toLowerCase()
      .split(RegExp(r'\s+'))
      .where((term) => term.isNotEmpty);
  if (terms.isEmpty) return projects;
  return projects.where((project) {
    final searchable =
        '${project.name} ${project.id} ${project.description ?? ''}'
            .toLowerCase();
    return terms.every(searchable.contains);
  }).toList();
}

class ProjectsScreen extends ConsumerStatefulWidget {
  const ProjectsScreen({super.key});

  @override
  ConsumerState<ProjectsScreen> createState() => _ProjectsScreenState();
}

class _ProjectsScreenState extends ConsumerState<ProjectsScreen> {
  String _query = '';

  @override
  Widget build(BuildContext context) {
    final projects = ref.watch(projectsProvider);
    final active = ref.watch(activeProjectIdProvider);
    final contents = ref.watch(projectContentsProvider);
    return Padding(
      padding: const EdgeInsets.all(20),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          WdsPageHeader(
            eyebrow: 'Workspace',
            title: 'Projects',
            description:
                'Group definitions. Selecting one filters the designers and new definitions join it.',
            actions: [
              WdsButton(
                label: 'From a template',
                icon: Icons.dashboard_customize_outlined,
                variant: WdsButtonVariant.secondary,
                onPressed: () => ref
                    .read(selectedNavKeyProvider.notifier)
                    .state = 'workspace',
              ),
              WdsButton(
                label: 'New project',
                icon: Icons.add_rounded,
                onPressed: () => _edit(context, ref, null, null),
              ),
            ],
          ),
          const SizedBox(height: 16),
          WdsFilterToolbar(
            search: WdsSearchField(
              hint: 'Search projects by name, ID or description…',
              onChanged: (value) => setState(() => _query = value),
            ),
            actions: [
              WdsButton(
                label: 'All definitions',
                icon: Icons.layers_outlined,
                variant: WdsButtonVariant.secondary,
                onPressed: () =>
                    changeWorkspaceProjectScope(context, ref, null),
              ),
            ],
          ),
          const SizedBox(height: 16),
          Expanded(
            child: projects.when(
              loading: () => const LoadingView(),
              error: (error, _) => ErrorView(
                message: errText(error),
                needsSettings: needsSettings(error),
                onPressed: () => ref
                    .read(selectedNavKeyProvider.notifier)
                    .state = 'settings',
                onRetry: () => ref.invalidate(projectsProvider),
              ),
              data: (items) {
                if (items.isEmpty) {
                  return WdsEmptyState(
                    icon: Icons.folder_open_rounded,
                    title: 'No projects yet',
                    description:
                        'Create one to group related agents, pipelines and processes.',
                    action: WdsButton(
                      label: 'New project',
                      icon: Icons.add_rounded,
                      onPressed: () => _edit(context, ref, null, null),
                    ),
                  );
                }
                final filtered = filterProjects(items, _query);
                if (filtered.isEmpty) {
                  return const WdsEmptyState(
                    icon: Icons.search_off_rounded,
                    title: 'No matching projects',
                    description:
                        'Try a different name, project ID or description.',
                  );
                }
                return WdsDataTable<Project>(
                  rows: filtered,
                  rowKey: (project) => project.id,
                  columns: [
                    WdsDataColumn<Project>(
                      label: 'Project',
                      cellBuilder: (context, project) => ConstrainedBox(
                        constraints:
                            const BoxConstraints(minWidth: 140, maxWidth: 260),
                        child: Text(project.name,
                            style: Theme.of(context)
                                .textTheme
                                .bodyMedium
                                ?.copyWith(fontWeight: FontWeight.w600)),
                      ),
                    ),
                    WdsDataColumn<Project>(
                      label: 'Description',
                      cellBuilder: (context, project) => ConstrainedBox(
                        constraints:
                            const BoxConstraints(minWidth: 180, maxWidth: 360),
                        child: Text(
                          project.description?.isNotEmpty == true
                              ? project.description!
                              : project.id,
                          maxLines: 2,
                          overflow: TextOverflow.ellipsis,
                          style: Theme.of(context).textTheme.bodySmall,
                        ),
                      ),
                    ),
                    WdsDataColumn<Project>(
                      label: 'Contains',
                      cellBuilder: (context, project) => ConstrainedBox(
                        key: ValueKey('contains-${project.id}'),
                        constraints:
                            const BoxConstraints(minWidth: 120, maxWidth: 260),
                        child: Text(
                          contents.when(
                            data: (m) =>
                                (m[project.id] ?? const ProjectContents({}))
                                    .summary,
                            loading: () => '…',
                            error: (_, __) => '—',
                          ),
                          style: Theme.of(context).textTheme.bodySmall,
                        ),
                      ),
                    ),
                    WdsDataColumn<Project>(
                      label: 'Selection',
                      cellBuilder: (context, project) => Row(
                        mainAxisSize: MainAxisSize.min,
                        children: [
                          Radio<String?>(
                            value: project.id,
                            groupValue: active,
                            onChanged: (value) async {
                              if (value != null) {
                                await changeWorkspaceProjectScope(
                                  context,
                                  ref,
                                  value,
                                );
                              }
                            },
                          ),
                          if (active == project.id)
                            const WdsBadge(
                                label: 'Active',
                                tone: WdsBadgeTone.success,
                                dense: true),
                        ],
                      ),
                    ),
                  ],
                  rowActionsBuilder: (context, project) => Row(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      WdsIconButton(
                        tooltip: 'Open project',
                        icon: Icons.open_in_new_rounded,
                        onPressed: () => _open(
                          context,
                          ref,
                          project,
                          contents.value?[project.id],
                        ),
                      ),
                      WdsIconButton(
                        tooltip: 'Rename project',
                        icon: Icons.edit_outlined,
                        onPressed: () =>
                            _edit(context, ref, project.id, project.name),
                      ),
                      WdsIconButton(
                        tooltip: 'Delete project',
                        icon: Icons.delete_outline_rounded,
                        onPressed: () => _delete(context, ref, project),
                      ),
                    ],
                  ),
                  emptyTitle: 'No projects found',
                );
              },
            ),
          ),
        ],
      ),
    );
  }

  /// Makes [project] the active one and opens the section that suits what it holds (the designers then show only its definitions).
  Future<void> _open(
    BuildContext context,
    WidgetRef ref,
    Project project,
    ProjectContents? held,
  ) async {
    if (!await changeWorkspaceProjectScope(context, ref, project.id)) return;
    final section = (held ?? const ProjectContents({})).openKey;
    final mode = ref.read(effectiveModeProvider);
    final next = modeForOpening(mode, section);
    if (next != mode) ref.read(studioModeProvider.notifier).state = next;
    ref.read(selectedNavKeyProvider.notifier).state = section;
  }

  Future<void> _delete(
      BuildContext context, WidgetRef ref, Project project) async {
    final confirmed = await showDialog<bool>(
          context: context,
          builder: (dialogContext) => AlertDialog(
            title: Text('Delete "${project.name}"?'),
            content: const Text(
                'Definitions in it are not deleted, only the grouping.'),
            actions: [
              TextButton(
                  onPressed: () => Navigator.pop(dialogContext, false),
                  child: const Text('Cancel')),
              FilledButton(
                  onPressed: () => Navigator.pop(dialogContext, true),
                  child: const Text('Delete')),
            ],
          ),
        ) ??
        false;
    if (!confirmed) return;
    final isActiveProject = ref.read(activeProjectIdProvider) == project.id;
    if (isActiveProject &&
        !await confirmWorkspaceProjectScopeChange(context, ref)) {
      return;
    }
    try {
      await ref.read(repositoryProvider).deleteProject(project.id);
      // The delete request may complete after the user has switched scopes.
      // Clear the selection only when the deleted project is still active.
      if (ref.read(activeProjectIdProvider) == project.id) {
        applyWorkspaceProjectScope(ref, null);
      }
      ref.invalidate(projectsProvider);
    } catch (error) {
      if (context.mounted) showToast(context, errText(error), isError: true);
    }
  }

  Future<void> _edit(
      BuildContext context, WidgetRef ref, String? id, String? current) async {
    final others = (ref.read(projectsProvider).value ?? const [])
        .where((project) => project.id != id)
        .map((project) => project.name)
        .toList();
    final repo = ref.read(repositoryProvider);

    Future<void> save(String name) async {
      if (id == null) {
        await repo.createProject(name);
      } else {
        await repo.updateProject(id, name);
      }
    }

    final saved = await showDialog<bool>(
      context: context,
      barrierDismissible: false,
      builder: (_) => ProjectEditDialog(
        id: id,
        current: current,
        others: others,
        onSave: save,
      ),
    );
    if (saved == true) ref.invalidate(projectsProvider);
  }
}

