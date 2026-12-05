import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/theme.dart';
import '../../core/widgets.dart';
import '../api/api_client.dart';
import '../studio/studio_modes.dart';
import '../../models/wayang.dart';
import '../../design_system/wds.dart';
import '../../providers/app_providers.dart';
import '../shell/mode_picker.dart';

WdsExecutionStatus dashboardRunStatus(RunStatus status) => switch (status) {
      RunStatus.running => WdsExecutionStatus.running,
      RunStatus.waiting => WdsExecutionStatus.queued,
      RunStatus.completed => WdsExecutionStatus.succeeded,
      RunStatus.failed => WdsExecutionStatus.failed,
      RunStatus.cancelled => WdsExecutionStatus.cancelled,
    };

Color runStatusColor(RunStatus status) => switch (status) {
      RunStatus.running => AppColors.primaryBright,
      RunStatus.waiting => AppColors.warning,
      RunStatus.completed => AppColors.success,
      RunStatus.failed => AppColors.danger,
      RunStatus.cancelled => AppColors.textMutedDark,
    };

/// The guide for someone new in the full workspace: connect, design a process, run it ([firstRunStepsFor] has the other modes).
/// A design-only server has no "run" step. Empty when everything is done (the guide then disappears).
List<FirstRunStep> firstRunSteps(
        {required bool connected,
        required int processes,
        required int runs,
        bool executes = true}) =>
    firstRunStepsFor(StudioMode.all,
        connected: connected,
        processes: processes,
        agents: 0,
        pipelines: 0,
        runs: runs,
        executes: executes);

/// Compose-mode overview. Every metric and activity item comes from the API;
/// refresh revalidates the same providers used by the rest of Studio.
class DashboardScreen extends ConsumerWidget {
  const DashboardScreen({super.key});

  void _refresh(WidgetRef ref) {
    ref.invalidate(runsProvider);
    ref.invalidate(tasksProvider);
    ref.invalidate(definitionsProvider(DefinitionKind.process));
    ref.invalidate(definitionsProvider(DefinitionKind.decision));
    ref.invalidate(definitionsProvider(DefinitionKind.agent));
  }

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final runs = ref.watch(runsProvider);
    final tasks = ref.watch(tasksProvider);
    final processes = ref.watch(definitionsProvider(DefinitionKind.process));
    final decisions = ref.watch(definitionsProvider(DefinitionKind.decision));
    final agents = ref.watch(definitionsProvider(DefinitionKind.agent));
    final mode = ref.watch(effectiveModeProvider);
    final executes = ref
        .watch(executesProvider)
        .maybeWhen(data: (v) => v, orElse: () => true);

    String count(AsyncValue<List<Object?>> value) => value.when(
          data: (items) => '${items.length}',
          loading: () => '…',
          error: (_, __) => '—',
        );

    final hasError = runs.hasError ||
        tasks.hasError ||
        processes.hasError ||
        decisions.hasError ||
        agents.hasError;
    final Object? firstError = [
      runs.error,
      tasks.error,
      processes.error,
      decisions.error,
      agents.error
    ].whereType<Object>().firstOrNull;
    final connection = firstError != null && needsSettings(firstError);

    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: 24, vertical: 22),
      child: Center(
        child: ConstrainedBox(
          constraints: const BoxConstraints(maxWidth: 1480),
          child: RefreshIndicator(
            onRefresh: () async {
              _refresh(ref);
              await Future.wait([
                ref.refresh(runsProvider.future).then((_) {}),
                ref.refresh(tasksProvider.future).then((_) {}),
                ref
                    .refresh(definitionsProvider(DefinitionKind.process).future)
                    .then((_) {}),
                ref
                    .refresh(
                        definitionsProvider(DefinitionKind.decision).future)
                    .then((_) {}),
                ref
                    .refresh(definitionsProvider(DefinitionKind.agent).future)
                    .then((_) {}),
              ]);
            },
            child: ListView(
              physics: const AlwaysScrollableScrollPhysics(),
              children: [
                WdsPageHeader(
                  title: 'Overview',
                  description: 'Your workflow design workspace at a glance.',
                  eyebrow: 'Studio',
                  actions: [
                    WdsIconButton(
                      tooltip: 'Refresh overview',
                      icon: Icons.refresh_rounded,
                      onPressed: () => _refresh(ref),
                    ),
                  ],
                ),
                const SizedBox(height: 12),
                Row(
                  children: [
                    WdsBadge(
                      label:
                          mode == StudioMode.all ? 'COMPOSE MODE' : mode.label,
                      tone: WdsBadgeTone.brand,
                      icon: mode == StudioMode.all
                          ? Icons.edit_note_rounded
                          : mode.icon,
                    ),
                    const SizedBox(width: 8),
                    const Expanded(
                      child: Text(
                        'Design and validate here. Deployments run in purpose-built Wayang runtimes.',
                        style: TextStyle(
                            fontSize: 11.5, color: AppColors.textMutedDark),
                      ),
                    ),
                  ],
                ),
                const SizedBox(height: 20),
                if (hasError) ...[
                  WdsSurface(
                    borderColor: AppColors.warning.withValues(alpha: 0.45),
                    child: Row(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        const Icon(Icons.info_outline_rounded,
                            color: AppColors.warning),
                        const SizedBox(width: 12),
                        Expanded(
                          child: Text(
                            connection
                                ? errText(firstError)
                                : 'Some overview data could not be loaded. Check the API connection in Settings; available sections remain usable.',
                            style: Theme.of(context).textTheme.bodySmall,
                          ),
                        ),
                        if (connection)
                          TextButton(
                            onPressed: () => ref
                                .read(selectedNavKeyProvider.notifier)
                                .state = 'settings',
                            child: const Text('Open Settings'),
                          ),
                        TextButton(
                          onPressed: () => _refresh(ref),
                          child: const Text('Retry'),
                        ),
                      ],
                    ),
                  ),
                  const SizedBox(height: 16),
                ],
                _DashboardHero(
                  mode: mode,
                  onPrimary: () => ref
                      .read(selectedNavKeyProvider.notifier)
                      .state = mode.startKey ?? 'agents',
                  onSecondary: () => ref
                      .read(selectedNavKeyProvider.notifier)
                      .state = 'workspace',
                ),
                const SizedBox(height: 14),
                _RuntimeStatusCard(
                  checking: !runs.hasValue &&
                      !tasks.hasValue &&
                      !processes.hasValue &&
                      !decisions.hasValue &&
                      !agents.hasValue &&
                      !hasError,
                  connected: !connection &&
                      !hasError &&
                      (runs.hasValue ||
                          tasks.hasValue ||
                          processes.hasValue ||
                          decisions.hasValue ||
                          agents.hasValue),
                  partial: hasError && !connection,
                  message: connection ? errText(firstError) : null,
                  onSettings: () => ref
                      .read(selectedNavKeyProvider.notifier)
                      .state = 'settings',
                  onRetry: () => _refresh(ref),
                ),
                const SizedBox(height: 18),
                _QuickActions(
                  mode: mode,
                  onOpen: (key) =>
                      ref.read(selectedNavKeyProvider.notifier).state = key,
                ),
                const SizedBox(height: 18),
                if (ref.watch(studioModeProvider) == null) ...[
                  const ModeWelcome(),
                  const SizedBox(height: 16)
                ],
                Builder(builder: (context) {
                  final mode = ref.watch(effectiveModeProvider);
                  final pipelines = mode == StudioMode.integration
                      ? ref.watch(definitionsProvider(DefinitionKind.pipeline))
                      : null;
                  final steps = firstRunStepsFor(
                    mode,
                    connected: runs.hasValue ||
                        tasks.hasValue ||
                        processes.hasValue ||
                        decisions.hasValue ||
                        agents.hasValue,
                    processes: processes.valueOrNull?.length ?? 0,
                    agents: agents.valueOrNull?.length ?? 0,
                    pipelines: pipelines?.valueOrNull?.length ?? 0,
                    runs: runs.valueOrNull?.length ?? 0,
                    executes: executes,
                  );
                  // Wait for the answers so the guide does not flash up while the counts are still loading.
                  if (steps.isEmpty ||
                      processes.isLoading ||
                      runs.isLoading ||
                      agents.isLoading ||
                      (pipelines?.isLoading ?? false))
                    return const SizedBox.shrink();
                  return Padding(
                    padding: const EdgeInsets.only(bottom: 16),
                    child: WdsSurface(
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Text('Getting started',
                              style: Theme.of(context).textTheme.titleSmall),
                          const SizedBox(height: 8),
                          for (final step in steps)
                            ListTile(
                              dense: true,
                              contentPadding: EdgeInsets.zero,
                              leading: Icon(
                                step.done
                                    ? Icons.check_circle_rounded
                                    : Icons.radio_button_unchecked_rounded,
                                color: step.done
                                    ? AppColors.success
                                    : AppColors.textMutedDark,
                              ),
                              title: Text(step.title),
                              subtitle: Text(step.detail),
                              trailing: step.done
                                  ? null
                                  : const Icon(Icons.chevron_right_rounded),
                              onTap: step.done
                                  ? null
                                  : () => ref
                                      .read(selectedNavKeyProvider.notifier)
                                      .state = step.navKey,
                            ),
                          Align(
                            alignment: Alignment.centerLeft,
                            child: TextButton.icon(
                              key: const ValueKey('start-from-template'),
                              onPressed: () => ref
                                  .read(selectedNavKeyProvider.notifier)
                                  .state = 'workspace',
                              icon: const Icon(
                                  Icons.dashboard_customize_outlined,
                                  size: 18),
                              label: const Text(
                                  'Or start from a template (Workspace)'),
                            ),
                          ),
                        ],
                      ),
                    ),
                  );
                }),
                LayoutBuilder(
                  builder: (context, constraints) {
                    final columns = constraints.maxWidth >= 1050
                        ? 4
                        : constraints.maxWidth >= 620
                            ? 2
                            : 1;
                    final spacing = 12.0;
                    final width =
                        (constraints.maxWidth - spacing * (columns - 1)) /
                            columns;
                    return Wrap(
                      spacing: spacing,
                      runSpacing: spacing,
                      children: [
                        for (final k in overviewKpis(mode, executes: executes))
                          SizedBox(
                            width: width,
                            child: switch (k) {
                              Kpi.processes => KpiCard(
                                  label: 'Processes',
                                  value: count(processes),
                                  icon: Icons.account_tree_rounded),
                              Kpi.decisions => KpiCard(
                                  label: 'Decision tables',
                                  value: count(decisions),
                                  icon: Icons.rule_folder_rounded,
                                  accent: AppColors.secondary),
                              Kpi.agents => KpiCard(
                                  label: 'Agent definitions',
                                  value: count(agents),
                                  icon: Icons.smart_toy_outlined,
                                  accent: AppColors.tertiary),
                              Kpi.skills => KpiCard(
                                  label: 'Skills',
                                  value: count(ref.watch(definitionsProvider(
                                      DefinitionKind.skill))),
                                  icon: Icons.extension_outlined,
                                  accent: AppColors.secondary),
                              Kpi.pipelines => KpiCard(
                                  label: 'Pipelines',
                                  value: count(ref.watch(definitionsProvider(
                                      DefinitionKind.pipeline))),
                                  icon: Icons.swap_horiz_rounded),
                              Kpi.runs => KpiCard(
                                  label: 'Runs',
                                  value: count(runs),
                                  icon: Icons.play_circle_outline_rounded,
                                  accent: AppColors.secondary),
                              Kpi.tasks => KpiCard(
                                  label: 'Open tasks',
                                  value: count(tasks),
                                  icon: Icons.inbox_rounded,
                                  accent: AppColors.warning),
                            },
                          ),
                      ],
                    );
                  },
                ),
                const SizedBox(height: 24),
                Row(
                  children: [
                    const Expanded(
                        child: WdsSectionHeader(
                            title: 'Needs your attention',
                            description: 'Human tasks and pending work.')),
                    TextButton(
                      onPressed: () => ref
                          .read(selectedNavKeyProvider.notifier)
                          .state = 'tasks',
                      child: const Text('Open inbox'),
                    ),
                  ],
                ),
                const SizedBox(height: 8),
                _TaskQueueCard(
                    tasks: tasks,
                    onOpen: () => ref
                        .read(selectedNavKeyProvider.notifier)
                        .state = 'tasks'),
                const SizedBox(height: 24),
                Row(
                  children: [
                    const Expanded(
                        child: WdsSectionHeader(
                            title: 'Recently updated',
                            description: 'Your latest design work.')),
                    TextButton(
                      onPressed: () => ref
                          .read(selectedNavKeyProvider.notifier)
                          .state = mode.startKey ?? 'agents',
                      child: const Text('Browse'),
                    ),
                  ],
                ),
                const SizedBox(height: 8),
                _RecentDefinitions(
                  definitions: [
                    ...?processes.valueOrNull,
                    ...?decisions.valueOrNull,
                    ...?agents.valueOrNull,
                    ...?ref
                        .watch(definitionsProvider(DefinitionKind.skill))
                        .valueOrNull,
                    ...?ref
                        .watch(definitionsProvider(DefinitionKind.pipeline))
                        .valueOrNull,
                  ],
                  onOpen: (kind) => ref
                      .read(selectedNavKeyProvider.notifier)
                      .state = switch (kind) {
                    DefinitionKind.process => 'bpmn',
                    DefinitionKind.decision => 'dmn',
                    DefinitionKind.agent => 'agents',
                    DefinitionKind.skill => 'skills',
                    DefinitionKind.pipeline => 'pipelines',
                  },
                ),
                const SizedBox(height: 26),
                Row(
                  children: [
                    const Expanded(
                        child: WdsSectionHeader(title: 'Recent runs')),
                    TextButton.icon(
                      onPressed: () => ref
                          .read(selectedNavKeyProvider.notifier)
                          .state = 'runs',
                      icon: const Icon(Icons.arrow_forward_rounded, size: 15),
                      label: const Text('All runs'),
                    ),
                  ],
                ),
                const SizedBox(height: 8),
                runs.when(
                  loading: () =>
                      const LoadingView(label: 'Loading recent runs…'),
                  error: (error, _) => WdsSurface(
                    child: Text(
                      'Runs are unavailable: ${errText(error)}',
                      style: const TextStyle(
                          color: AppColors.textSecondaryDark, fontSize: 12),
                    ),
                  ),
                  data: (items) => items.isEmpty
                      ? const WdsEmptyState(
                          icon: Icons.play_circle_outline_rounded,
                          title: 'No executions yet',
                          description:
                              'Run a workflow from a designer to see execution activity here.',
                        )
                      : WdsSurface(
                          padding: EdgeInsets.zero,
                          child: Column(
                            children: [
                              for (var index = 0;
                                  index < items.take(8).length;
                                  index++) ...[
                                if (index > 0)
                                  const Divider(
                                      height: 1, indent: 16, endIndent: 16),
                                Builder(
                                  builder: (context) {
                                    final run = items[index];
                                    return ListTile(
                                      contentPadding:
                                          const EdgeInsets.symmetric(
                                        horizontal: 16,
                                        vertical: 4,
                                      ),
                                      leading: Container(
                                        width: 34,
                                        height: 34,
                                        decoration: BoxDecoration(
                                          color: AppColors.primary
                                              .withValues(alpha: 0.12),
                                          borderRadius:
                                              BorderRadius.circular(9),
                                        ),
                                        child: const Icon(
                                          Icons.account_tree_outlined,
                                          size: 17,
                                          color: AppColors.primaryBright,
                                        ),
                                      ),
                                      title: Text(
                                        '${run.processId} · v${run.version}',
                                        maxLines: 1,
                                        overflow: TextOverflow.ellipsis,
                                        style: const TextStyle(
                                          fontSize: 12.5,
                                          fontWeight: FontWeight.w600,
                                        ),
                                      ),
                                      subtitle: SelectableText(
                                        run.id,
                                        maxLines: 1,
                                        style: const TextStyle(
                                          fontSize: 10.5,
                                          color: AppColors.textMutedDark,
                                        ),
                                      ),
                                      trailing: WdsExecutionStatusIndicator(
                                        status: dashboardRunStatus(run.status),
                                        label: run.status.name,
                                        compact: true,
                                      ),
                                      onTap: () {
                                        ref
                                            .read(
                                                selectedRunIdProvider.notifier)
                                            .state = run.id;
                                        ref
                                            .read(
                                                selectedNavKeyProvider.notifier)
                                            .state = 'runs';
                                      },
                                    );
                                  },
                                ),
                              ],
                            ],
                          ),
                        ),
                ),
                const SizedBox(height: 20),
                const WdsSurface(
                  child: Row(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Icon(Icons.lightbulb_outline_rounded,
                          color: AppColors.secondary),
                      SizedBox(width: 12),
                      Expanded(
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            Text(
                              'Compose once, deploy selectively',
                              style: TextStyle(
                                  fontSize: 12.5, fontWeight: FontWeight.w700),
                            ),
                            SizedBox(height: 4),
                            Text(
                              'Use the full component library while designing. Wayang packaging selects only the components and runtime capabilities required by each release.',
                              style: TextStyle(
                                fontSize: 11.5,
                                height: 1.45,
                                color: AppColors.textSecondaryDark,
                              ),
                            ),
                          ],
                        ),
                      ),
                    ],
                  ),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}

class _DashboardHero extends StatelessWidget {
  const _DashboardHero(
      {required this.mode, required this.onPrimary, required this.onSecondary});
  final StudioMode mode;
  final VoidCallback onPrimary;
  final VoidCallback onSecondary;

  @override
  Widget build(BuildContext context) {
    final title = switch (mode) {
      StudioMode.agent => 'Build an agent that gets work done.',
      StudioMode.process => 'Turn business processes into working systems.',
      StudioMode.integration => 'Connect systems. Move work forward.',
      StudioMode.all => 'Build, connect and automate in one workspace.',
    };
    final action = switch (mode) {
      StudioMode.agent => 'Open agent builder',
      StudioMode.process => 'Design a process',
      StudioMode.integration => 'Build a pipeline',
      StudioMode.all => 'Start building',
    };
    return Container(
      width: double.infinity,
      padding: const EdgeInsets.all(22),
      decoration: BoxDecoration(
        gradient: const LinearGradient(
          begin: Alignment.topLeft,
          end: Alignment.bottomRight,
          colors: [AppColors.primary, Color(0xFF4540A8), Color(0xFF176D78)],
        ),
        borderRadius: BorderRadius.circular(18),
      ),
      child: LayoutBuilder(
        builder: (context, constraints) {
          final compact = constraints.maxWidth < 560;
          final copy = Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Row(
                mainAxisSize: MainAxisSize.min,
                children: [
                  const Icon(Icons.auto_awesome_rounded,
                      color: Colors.white70, size: 14),
                  const SizedBox(width: 7),
                  Text(mode.tagline.toUpperCase(),
                      style: const TextStyle(
                          color: Colors.white70,
                          fontSize: 10,
                          fontWeight: FontWeight.w800,
                          letterSpacing: 1.1)),
                ],
              ),
              const SizedBox(height: 8),
              Text(title,
                  style: Theme.of(context).textTheme.headlineSmall?.copyWith(
                      color: Colors.white,
                      fontWeight: FontWeight.w800,
                      height: 1.12)),
              const SizedBox(height: 8),
              const Text(
                  'Design with reusable components, validate your work, and publish it to the runtime that fits.',
                  style: TextStyle(
                      color: Colors.white70, fontSize: 12.5, height: 1.45)),
              const SizedBox(height: 16),
              Wrap(
                spacing: 8,
                runSpacing: 8,
                children: [
                  FilledButton.icon(
                    onPressed: onPrimary,
                    icon: const Icon(Icons.add_rounded, size: 18),
                    label: Text(action),
                    style: FilledButton.styleFrom(
                        foregroundColor: AppColors.primary,
                        backgroundColor: Colors.white),
                  ),
                  OutlinedButton.icon(
                    onPressed: onSecondary,
                    icon: const Icon(Icons.dashboard_customize_outlined,
                        size: 17),
                    label: const Text('Explore templates'),
                    style: OutlinedButton.styleFrom(
                        foregroundColor: Colors.white,
                        side: const BorderSide(color: Colors.white54)),
                  ),
                ],
              ),
            ],
          );
          if (compact) return copy;
          return Row(
            children: [
              Expanded(flex: 5, child: copy),
              const SizedBox(width: 24),
              const Expanded(
                  flex: 3,
                  child: Align(
                      alignment: Alignment.centerRight,
                      child: Icon(Icons.hub_rounded,
                          size: 112, color: Color(0x55FFFFFF)))),
            ],
          );
        },
      ),
    );
  }
}

class _RuntimeStatusCard extends StatelessWidget {
  const _RuntimeStatusCard(
      {required this.checking,
      required this.connected,
      required this.partial,
      required this.onSettings,
      required this.onRetry,
      this.message});
  final bool checking;
  final bool connected;
  final bool partial;
  final String? message;
  final VoidCallback onSettings;
  final VoidCallback onRetry;

  @override
  Widget build(BuildContext context) {
    final color = checking
        ? AppColors.info
        : connected
            ? AppColors.success
            : AppColors.warning;
    final title = checking
        ? 'Checking workspace connection'
        : connected
            ? 'Workspace connected'
            : partial
                ? 'Some workspace data is unavailable'
                : 'Runtime connection needs attention';
    final detail = checking
        ? 'Checking the configured Wayang API and loading your workspace data.'
        : connected
            ? 'Studio can reach the configured API. Runtime execution capability is shown separately by your server profile.'
            : message ??
                'Some requests could not be completed. Your local design workspace remains available.';
    return WdsSurface(
      padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 13),
      child: Row(
        children: [
          Container(
            width: 36,
            height: 36,
            decoration: BoxDecoration(
                color: color.withValues(alpha: .12),
                borderRadius: BorderRadius.circular(10)),
            child: Icon(
                checking
                    ? Icons.sync_rounded
                    : connected
                        ? Icons.cloud_done_outlined
                        : Icons.cloud_off_outlined,
                color: color,
                size: 19),
          ),
          const SizedBox(width: 12),
          Expanded(
              child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                Text(title, style: Theme.of(context).textTheme.titleSmall),
                const SizedBox(height: 2),
                Text(detail, style: Theme.of(context).textTheme.bodySmall),
              ])),
          if (!checking && !connected) ...[
            TextButton(onPressed: onRetry, child: const Text('Retry')),
            TextButton(onPressed: onSettings, child: const Text('Settings')),
          ],
          if (checking)
            const SizedBox(
                width: 18,
                height: 18,
                child: CircularProgressIndicator(strokeWidth: 2)),
        ],
      ),
    );
  }
}

class _DashboardAction {
  const _DashboardAction(this.title, this.description, this.icon, this.navKey);
  final String title;
  final String description;
  final IconData icon;
  final String navKey;
}

class _QuickActions extends StatelessWidget {
  const _QuickActions({required this.mode, required this.onOpen});
  final StudioMode mode;
  final ValueChanged<String> onOpen;

  @override
  Widget build(BuildContext context) {
    final actions = switch (mode) {
      StudioMode.agent => const [
          _DashboardAction('Agents', 'Create and configure an agent',
              Icons.smart_toy_outlined, 'agents'),
          _DashboardAction('Skills', 'Package reusable capabilities',
              Icons.auto_awesome_outlined, 'skills'),
          _DashboardAction('Connections', 'Connect tools and services',
              Icons.hub_outlined, 'mcp'),
        ],
      StudioMode.process => const [
          _DashboardAction('Process designer', 'Model a business workflow',
              Icons.account_tree_outlined, 'bpmn'),
          _DashboardAction('Decision tables', 'Define business rules',
              Icons.rule_folder_outlined, 'dmn'),
          _DashboardAction('Agents', 'Add intelligent process steps',
              Icons.smart_toy_outlined, 'agents'),
        ],
      StudioMode.integration => const [
          _DashboardAction('Pipelines', 'Compose integration flows',
              Icons.schema_outlined, 'pipelines'),
          _DashboardAction('Mapper', 'Transform and map data',
              Icons.swap_horiz_rounded, 'mapper'),
          _DashboardAction('Channels', 'Manage message endpoints',
              Icons.forum_outlined, 'channels'),
        ],
      StudioMode.all => const [
          _DashboardAction('New agent', 'Build an AI-powered agent',
              Icons.smart_toy_outlined, 'agents'),
          _DashboardAction('New process', 'Design a business workflow',
              Icons.account_tree_outlined, 'bpmn'),
          _DashboardAction('New pipeline', 'Connect systems and data',
              Icons.schema_outlined, 'pipelines'),
          _DashboardAction('Connect MCP', 'Add tools and external services',
              Icons.hub_outlined, 'mcp'),
          _DashboardAction('Create a skill', 'Package reusable capabilities',
              Icons.auto_awesome_outlined, 'skills'),
        ],
    };
    return Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
      const WdsSectionHeader(
          title: 'Quick actions',
          description: 'Jump straight into the work you do most.'),
      const SizedBox(height: 8),
      LayoutBuilder(builder: (context, constraints) {
        final columns = constraints.maxWidth >= 920
            ? 3
            : constraints.maxWidth >= 560
                ? 2
                : 1;
        final gap = 10.0;
        final width = (constraints.maxWidth - gap * (columns - 1)) / columns;
        return Wrap(spacing: gap, runSpacing: gap, children: [
          for (final action in actions)
            SizedBox(
                width: width,
                child: OutlinedButton(
                  key: ValueKey('dashboard-action-${action.navKey}'),
                  onPressed: () => onOpen(action.navKey),
                  style: OutlinedButton.styleFrom(
                      padding: const EdgeInsets.all(14),
                      alignment: Alignment.centerLeft,
                      shape: RoundedRectangleBorder(
                          borderRadius: BorderRadius.circular(12))),
                  child: Row(children: [
                    Icon(action.icon, color: AppColors.primaryBright, size: 21),
                    const SizedBox(width: 12),
                    Expanded(
                        child: Column(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: [
                          Text(action.title,
                              style: Theme.of(context).textTheme.titleSmall),
                          const SizedBox(height: 2),
                          Text(action.description,
                              style: Theme.of(context).textTheme.bodySmall,
                              maxLines: 2,
                              overflow: TextOverflow.ellipsis),
                        ])),
                    const Icon(Icons.arrow_forward_rounded, size: 16),
                  ]),
                )),
        ]);
      }),
    ]);
  }
}

class _TaskQueueCard extends StatelessWidget {
  const _TaskQueueCard({required this.tasks, required this.onOpen});
  final AsyncValue<List<TaskView>> tasks;
  final VoidCallback onOpen;

  @override
  Widget build(BuildContext context) {
    return tasks.when(
      loading: () => const WdsSurface(child: LinearProgressIndicator()),
      error: (_, __) => WdsSurface(
          child: Row(children: [
        const Icon(Icons.info_outline_rounded, color: AppColors.warning),
        const SizedBox(width: 10),
        const Expanded(child: Text('Task inbox is unavailable right now.')),
        TextButton(onPressed: onOpen, child: const Text('Open inbox')),
      ])),
      data: (items) {
        final pending = items
            .where((task) => task.kind.toLowerCase() == 'human')
            .take(4)
            .toList();
        if (pending.isEmpty) {
          return WdsSurface(
              child: Row(children: [
            const Icon(Icons.check_circle_outline_rounded,
                color: AppColors.success),
            const SizedBox(width: 10),
            const Expanded(
                child: Text('You’re all caught up. No pending human tasks.')),
            TextButton(onPressed: onOpen, child: const Text('View inbox')),
          ]));
        }
        return WdsSurface(
            padding: EdgeInsets.zero,
            child: Column(children: [
              for (var i = 0; i < pending.length; i++) ...[
                if (i > 0) const Divider(height: 1, indent: 16, endIndent: 16),
                ListTile(
                  dense: true,
                  leading: const Icon(Icons.assignment_turned_in_outlined,
                      color: AppColors.warning),
                  title: Text(pending[i].title?.trim().isNotEmpty == true
                      ? pending[i].title!
                      : 'Human task · ${pending[i].nodeId}'),
                  subtitle: Text(
                      'Run ${pending[i].runId} · ${pending[i].assignee ?? 'Unassigned'}',
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis),
                  trailing: const Icon(Icons.chevron_right_rounded),
                  onTap: onOpen,
                ),
              ],
            ]));
      },
    );
  }
}

class _RecentDefinitions extends StatelessWidget {
  const _RecentDefinitions({required this.definitions, required this.onOpen});
  final List<DefinitionSummary> definitions;
  final ValueChanged<DefinitionKind> onOpen;

  @override
  Widget build(BuildContext context) {
    final recent = [...definitions]..sort((a, b) {
        final aTime = a.updatedAt ?? DateTime.fromMillisecondsSinceEpoch(0);
        final bTime = b.updatedAt ?? DateTime.fromMillisecondsSinceEpoch(0);
        return bTime.compareTo(aTime);
      });
    if (recent.isEmpty) {
      return const WdsEmptyState(
          icon: Icons.folder_open_outlined,
          title: 'Your design workspace is ready',
          description:
              'Create an agent, process, decision table or integration to see recent work here.');
    }
    return WdsSurface(
        padding: EdgeInsets.zero,
        child: Column(children: [
          for (var i = 0; i < recent.take(5).length; i++) ...[
            if (i > 0) const Divider(height: 1, indent: 16, endIndent: 16),
            ListTile(
              dense: true,
              leading: Icon(switch (recent[i].kind) {
                DefinitionKind.process => Icons.account_tree_outlined,
                DefinitionKind.decision => Icons.rule_folder_outlined,
                DefinitionKind.agent => Icons.smart_toy_outlined,
                DefinitionKind.skill => Icons.auto_awesome_outlined,
                DefinitionKind.pipeline => Icons.schema_outlined,
              }),
              title: Text(recent[i].name,
                  maxLines: 1, overflow: TextOverflow.ellipsis),
              subtitle: Text(
                  '${recent[i].kind.label} · ${recent[i].isPublished ? 'Published v${recent[i].latestVersion}' : 'Draft'}'),
              trailing: const Icon(Icons.chevron_right_rounded),
              onTap: () => onOpen(recent[i].kind),
            ),
          ],
        ]));
  }
}
