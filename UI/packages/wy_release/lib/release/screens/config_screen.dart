import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:wds/components/empty_state.dart';
import 'package:wds/components/error_view.dart';
import 'package:wds/components/icon_button.dart';
import 'package:wds/components/loading_vew.dart';
import 'package:wds/components/page_header.dart';
import 'package:wds/components/panel_section_label.dart';
import 'package:wds/components/wds_button.dart';
import 'package:wds/components/wds_filter.dart';
import 'package:wds/components/wds_search.dart';
import 'package:wds/components/wds_surface.dart';
import 'package:wds/inspector.dart';
import 'package:wds/show_toast.dart';

import 'package:wy_studio_core/providers/repository_provider.dart';
import 'package:wy_network/api/api_client.dart';
import 'package:wy_network/api/wem_error_presentation.dart';
import 'package:wy_studio_core/providers/definition_provider.dart';
import '../models/config_item.dart';
import '../provider/config_provider.dart';
import '../services/secret_service.dart';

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
              WdsButton(
                label: 'Add setting',
                icon: Icons.add_rounded,
                onPressed: () => _edit(context, ref, scope, null),
              ),
            ],
          ),
          const SizedBox(height: 12),
          Row(
            children: [
              const Text('Scope  '),
              projects.maybeWhen(
                data: (list) => DropdownButton<String?>(
                  value: list.any((p) => p.id == scope) ? scope : null,
                  items: [
                    const DropdownMenuItem<String?>(
                      value: null,
                      child: Text('Whole tenant'),
                    ),
                    for (final p in list)
                      DropdownMenuItem<String?>(
                        value: p.id,
                        child: Text('Project: ${p.name}'),
                      ),
                  ],
                  onChanged: (v) =>
                      ref.read(configScopeProvider.notifier).state = v,
                ),
                orElse: () => const SizedBox.shrink(),
              ),
            ],
          ),
          const SizedBox(height: 8),
          WdsFilterToolbar(
            search: WdsSearchField(
              hint: 'Search settings',
              onChanged: (v) =>
                  ref.read(configSearchProvider.notifier).state = v,
            ),
          ),
          const SizedBox(height: 8),
          Expanded(
            child: items.when(
              loading: () => const LoadingView(),
              error: (e, _) => ErrorView(
                message: errText(e),
                needsSettings: needsSettings(e),
                onRetry: () => ref.invalidate(configProvider),
                onPressed: () {},
              ),
              data: (all) {
                final list = filterConfig(all, ref.watch(configSearchProvider));
                if (all.isEmpty) {
                  return const WdsEmptyState(
                    icon: Icons.tune_rounded,
                    title: 'No settings in this scope',
                  );
                }
                if (list.isEmpty) {
                  return const WdsEmptyState(
                    icon: Icons.search_off_rounded,
                    title: 'No setting matches',
                  );
                }
                return ListView(
                  children: [
                    for (final c in list)
                      Padding(
                        padding: const EdgeInsets.only(bottom: 8),
                        child: WdsSurface(
                          padding: EdgeInsets.zero,
                          child: ListTile(
                            title: Text(
                              c.key,
                              style: const TextStyle(
                                fontFamily: 'monospace',
                                fontWeight: FontWeight.w600,
                              ),
                            ),
                            subtitle: Text(
                              c.value,
                              maxLines: 3,
                              overflow: TextOverflow.ellipsis,
                              style: const TextStyle(
                                fontFamily: 'monospace',
                                fontSize: 12,
                              ),
                            ),
                            onTap: () => _edit(context, ref, scope, c),
                            trailing: WdsIconButton(
                              tooltip: 'Delete setting',
                              icon: Icons.delete_outline_rounded,
                              onPressed: () async {
                                final ok = await showConfirmDialog(
                                  context,
                                  title: 'Delete ${c.key}?',
                                  message: 'Nodes using it fail until it is set again.',
                                  confirmLabel: 'Delete',
                                  destructive: true,
                                );
                                if (!ok) return;
                                try {
                                  await ref
                                      .read(repositoryProvider)
                                      .deleteConfig(c.key, project: scope);
                                  ref.invalidate(configProvider);
                                } catch (e) {
                                  if (context.mounted) {
                                    showToast(
                                      context,
                                      errText(e),
                                      isError: true,
                                    );
                                  }
                                }
                              },
                            ),
                          ),
                        ),
                      ),
                  ],
                );
              },
            ),
          ),
        ],
      ),
    );
  }

  Future<void> _edit(
    BuildContext context,
    WidgetRef ref,
    String? scope,
    ConfigItem? existing,
  ) async {
    final key = TextEditingController(text: existing?.key ?? '');
    final value = TextEditingController(text: existing?.value ?? '');
    String? keyError;
    String? valueError;
    String? generalError;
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
              setState(() {
                keyError = nameProblem;
                valueError = null;
                generalError = null;
              });
              return;
            }
            final problem = configProblem(name, value.text);
            if (problem != null) {
              setState(() {
                keyError = null;
                valueError = problem;
                generalError = null;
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
              valueError = null;
              generalError = null;
            });
            try {
              await ref
                  .read(repositoryProvider)
                  .putConfig(name, value.text, project: scope);
              ref.invalidate(configProvider);
              if (ctx.mounted) Navigator.pop(ctx);
            } catch (e) {
              if (ctx.mounted) {
                final presentation = e is WayangApiException
                    ? WemErrorPresentation.fromException(e)
                    : null;
                const keyAliases = ['key', 'name', 'config.key'];
                const valueAliases = ['value', 'config.value'];
                final serverKeyError = presentation?.messageForField(
                  keyAliases,
                );
                final serverValueError = presentation?.messageForField(
                  valueAliases,
                );
                final unmatched =
                    presentation?.unmatchedFieldMessages([
                      ...keyAliases,
                      ...valueAliases,
                    ]) ??
                    const <String>[];
                setState(() {
                  saving = false;
                  keyError = serverKeyError;
                  valueError = serverValueError;
                  generalError = presentation == null
                      ? errText(e)
                      : (unmatched.isNotEmpty
                            ? unmatched.join('\n')
                            : (keyError == null && serverValueError == null
                                  ? presentation.displayMessage
                                  : null));
                });
              }
            }
          }

          return AlertDialog(
            title: Text(
              existing == null ? 'Add setting' : 'Edit ${existing.key}',
            ),
            content: SizedBox(
              width: 460,
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  WdsFieldGroup(
                    children: [
                      TextField(
                        controller: key,
                        enabled: existing == null && !saving,
                        autofocus: existing == null,
                        decoration: InputDecoration(
                          labelText: 'Name (e.g. BASE_URL)',
                          errorText: keyError,
                        ),
                      ),
                      TextField(
                        controller: value,
                        enabled: !saving,
                        minLines: 1,
                        maxLines: 6,
                        autofocus: existing != null,
                        decoration: InputDecoration(
                          labelText: 'Value',
                          errorText: valueError,
                        ),
                      ),
                    ],
                  ),
                  if (generalError != null) ...[
                    const SizedBox(height: 8),
                    Align(
                      alignment: Alignment.centerLeft,
                      child: Text(
                        generalError!,
                        style: TextStyle(
                          color: Theme.of(ctx).colorScheme.error,
                        ),
                      ),
                    ),
                  ],
                ],
              ),
            ),
            actions: [
              WdsButton(
                label: 'Cancel',
                variant: WdsButtonVariant.tertiary,
                onPressed: saving ? null : () => Navigator.pop(ctx),
              ),
              WdsButton(
                label: 'Save',
                isLoading: saving,
                onPressed: saving ? null : save,
              ),
            ],
          );
        },
      ),
    );
  }
}
