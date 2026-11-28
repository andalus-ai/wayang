import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/widgets.dart';
import '../../design_system/wds.dart';
import '../../data/api_client.dart';
import '../../data/workspace_model.dart';
import '../../providers/app_providers.dart';

/// The scope being edited: null is the whole tenant, otherwise a project id.
final configScopeProvider = StateProvider.autoDispose<String?>((ref) => null);

/// The text typed in the settings search box.
final configSearchProvider = StateProvider.autoDispose<String>((ref) => '');

/// Settings whose name or value contains every word of [query] (case-insensitive).
List<ConfigItem> filterConfig(List<ConfigItem> all, String query) {
  final words = query.toLowerCase().split(RegExp(r'\s+')).where((w) => w.isNotEmpty).toList();
  if (words.isEmpty) return all;
  return all.where((c) => words.every('${c.key} ${c.value}'.toLowerCase().contains)).toList();
}

final configProvider = FutureProvider.autoDispose<List<ConfigItem>>((ref) {
  final scope = ref.watch(configScopeProvider);
  return ref.watch(repositoryProvider).listConfig(project: scope);
});

/// Plain settings that differ per environment, used in node configs as `${config:NAME}`. Values are shown (they are not
/// secret); credentials belong in Secrets, and the server refuses names that look like one.
class ConfigScreen extends ConsumerWidget {
  const ConfigScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final scope = ref.watch(configScopeProvider);
    final items = ref.watch(configProvider);
    final projects = ref.watch(projectsProvider);
    return Padding(
      padding: const EdgeInsets.all(20),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          WdsPageHeader(
            title: 'Configuration',
            description: r'Settings per environment. Use in a node config as ${config:NAME}; a project value wins for that project.',
            actions: [
              WdsButton(label: 'Add setting', icon: Icons.add_rounded, onPressed: () => _edit(context, ref, scope, null)),
            ],
          ),
          const SizedBox(height: 12),
          Row(children: [
            const Text('Scope  '),
            projects.maybeWhen(
              data: (list) => DropdownButton<String?>(
                value: list.any((p) => p.id == scope) ? scope : null,
                items: [
                  const DropdownMenuItem<String?>(value: null, child: Text('Whole tenant')),
                  for (final p in list) DropdownMenuItem<String?>(value: p.id, child: Text('Project: ${p.name}')),
                ],
                onChanged: (v) => ref.read(configScopeProvider.notifier).state = v,
              ),
              orElse: () => const SizedBox.shrink(),
            ),
          ]),
          const SizedBox(height: 8),
          WdsFilterToolbar(
            search: WdsSearchField(hint: 'Search settings', onChanged: (v) => ref.read(configSearchProvider.notifier).state = v),
          ),
          const SizedBox(height: 8),
          Expanded(
            child: items.when(
              loading: () => const LoadingView(),
              error: (e, _) => ErrorView(message: errText(e), needsSettings: needsSettings(e), onRetry: () => ref.invalidate(configProvider)),
              data: (all) {
                final list = filterConfig(all, ref.watch(configSearchProvider));
                if (all.isEmpty) return const WdsEmptyState(icon: Icons.tune_rounded, title: 'No settings in this scope');
                if (list.isEmpty) return const WdsEmptyState(icon: Icons.search_off_rounded, title: 'No setting matches');
                return ListView(children: [
                      for (final c in list)
                        Padding(
                          padding: const EdgeInsets.only(bottom: 8),
                          child: WdsSurface(
                            padding: EdgeInsets.zero,
                            child: ListTile(
                              title: Text(c.key, style: const TextStyle(fontFamily: 'monospace', fontWeight: FontWeight.w600)),
                              subtitle: Text(c.value, maxLines: 3, overflow: TextOverflow.ellipsis, style: const TextStyle(fontFamily: 'monospace', fontSize: 12)),
                              onTap: () => _edit(context, ref, scope, c),
                              trailing: WdsIconButton(
                                tooltip: 'Delete setting',
                                icon: Icons.delete_outline_rounded,
                                onPressed: () async {
                                  final ok = await showConfirmDialog(context,
                                      title: 'Delete ${c.key}?',
                                      message: 'Nodes using it fail until it is set again.',
                                      confirmLabel: 'Delete',
                                      destructive: true);
                                  if (!ok) return;
                                  try {
                                    await ref.read(repositoryProvider).deleteConfig(c.key, project: scope);
                                    ref.invalidate(configProvider);
                                  } catch (e) {
                                    if (context.mounted) showToast(context, errText(e), isError: true);
                                  }
                                },
                              ),
                            ),
                          ),
                        ),
                    ]);
              },
            ),
          ),
        ],
      ),
    );
  }

  Future<void> _edit(BuildContext context, WidgetRef ref, String? scope, ConfigItem? existing) async {
    final key = TextEditingController(text: existing?.key ?? '');
    final value = TextEditingController(text: existing?.value ?? '');
    String? keyError;
    String? error;
    var saving = false; // a second press must not send the request twice
    await showDialog<void>(
      context: context,
      builder: (ctx) => StatefulBuilder(
        builder: (ctx, setState) {
          Future<void> save() async {
            if (saving) return;
            final name = key.text.trim();
            final nameProblem = configProblem(name, '');
            if (nameProblem != null) {
              setState(() => keyError = nameProblem);
              return;
            }
            final problem = configProblem(name, value.text);
            if (problem != null) {
              setState(() {
                keyError = null;
                error = problem;
              });
              return;
            }
            if (existing != null && value.text == existing.value) {
              Navigator.pop(ctx); // nothing changed: no request, no new version
              return;
            }
            setState(() {
              saving = true;
              keyError = null;
              error = null;
            });
            try {
              await ref.read(repositoryProvider).putConfig(name, value.text, project: scope);
              ref.invalidate(configProvider);
              if (ctx.mounted) Navigator.pop(ctx);
            } catch (e) {
              if (ctx.mounted) {
                setState(() {
                  saving = false;
                  error = errText(e);
                });
              }
            }
          }

          return AlertDialog(
            title: Text(existing == null ? 'Add setting' : 'Edit ${existing.key}'),
            content: SizedBox(
              width: 460,
              child: WdsFieldGroup(children: [
                TextField(
                  controller: key,
                  enabled: existing == null && !saving,
                  autofocus: existing == null,
                  decoration: InputDecoration(labelText: 'Name (e.g. BASE_URL)', errorText: keyError),
                ),
                TextField(
                  controller: value,
                  enabled: !saving,
                  minLines: 1,
                  maxLines: 6,
                  autofocus: existing != null,
                  decoration: InputDecoration(labelText: 'Value', errorText: error),
                ),
              ]),
            ),
            actions: [
              WdsButton(label: 'Cancel', variant: WdsButtonVariant.tertiary, onPressed: saving ? null : () => Navigator.pop(ctx)),
              WdsButton(label: 'Save', isLoading: saving, onPressed: saving ? null : save),
            ],
          );
        },
      ),
    );
  }
}
