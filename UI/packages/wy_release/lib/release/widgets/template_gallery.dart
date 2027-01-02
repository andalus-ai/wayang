import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:wds/components/badge.dart';
import 'package:wds/components/empty_state.dart';
import 'package:wds/components/section_header.dart';
import 'package:wds/components/wds_button.dart';
import 'package:wds/components/wds_surface.dart';
import 'package:wds/show_toast.dart';

import 'package:wy_network/api/api_client.dart';
import 'package:wy_studio_core/providers/repository_provider.dart';
import '../provider/template_provider.dart';
import 'package:wy_studio_core/studio/studio_helper.dart';
import 'package:wy_studio_core/studio/studio_modes.dart';
import 'package:wy_studio_core/studio/studio_provider.dart';
import '../models/import_export.dart';
import '../models/template_info.dart';
import 'report_view.dart';

/// Every starter template the server offers, with a form built from the server's own parameter list. A new template needs no
/// Studio change. Checking is a dry run; creating never starts anything (triggers arrive disabled).
class TemplateGallery extends ConsumerStatefulWidget {
  const TemplateGallery({super.key, required this.onCreated});

  /// Called after a project was created, so the caller can refresh its lists.
  final VoidCallback onCreated;

  @override
  ConsumerState<TemplateGallery> createState() => _TemplateGalleryState();
}

class _TemplateGalleryState extends ConsumerState<TemplateGallery> {
  String? _selected;
  final Map<String, TextEditingController> _text = {};
  final Map<String, bool> _flags = {};
  ImportReport? _report;
  bool _busy = false;
  final _search = TextEditingController();
  String? _category;
  bool _showAll = false;

  @override
  void dispose() {
    _search.dispose();
    for (final c in _text.values) {
      c.dispose();
    }
    super.dispose();
  }

  void _select(TemplateInfo t) {
    setState(() {
      _selected = t.id;
      _report = null;
      for (final c in _text.values) {
        c.dispose();
      }
      _text.clear();
      _flags.clear();
      for (final p in t.params) {
        if (p.isFlag) {
          _flags[p.name] = p.defaultValue == 'true';
        } else {
          _text[p.name] = TextEditingController(text: p.defaultValue ?? '');
        }
      }
    });
  }

  Map<String, String> _values() => {
    for (final e in _text.entries) e.key: e.value.text,
    for (final e in _flags.entries) e.key: '${e.value}',
  };

  Future<void> _run(TemplateInfo t, {required bool dry}) async {
    setState(() => _busy = true);
    try {
      final r = await ref
          .read(repositoryProvider)
          .instantiateTemplate(t.id, t.request(_values()), dryRun: dry);
      if (!mounted) return;
      setState(() => _report = r);
      if (!dry) {
        widget.onCreated();
        if (r.ok) {
          showToast(
            context,
            t.secrets.isEmpty
                ? 'Created. Triggers are off until you enable them.'
                : 'Created. Triggers are off: set ${t.secrets.join(', ')} under Secrets, then enable them.',
          );
        }
      }
    } catch (e) {
      if (mounted) {
        setState(() => _report = null);
        showToast(context, errText(e));
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final templates = ref.watch(templatesProvider);
    final mode = ref.watch(effectiveModeProvider);
    return WdsSurface(
      padding: EdgeInsets.zero,
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            const WdsSectionHeader(
              title: 'Template gallery',
              description: 'Create a project from a server-provided template. Check first; created triggers remain disabled.',
            ),
            const SizedBox(height: 8),
            templates.when(
              loading: () => const LinearProgressIndicator(),
              error: (e, _) => Text(errText(e)),
              data: (list) {
                if (list.isEmpty) {
                  return const WdsEmptyState(
                    icon: Icons.dashboard_customize_outlined,
                    title: 'No templates available',
                    description: 'This server offers no templates (its profile has no agents).',
                  );
                }
                final shown = filterTemplates(
                  list,
                  query: _search.text,
                  category: _category,
                  mode: mode,
                  showAll: _showAll,
                );
                final hidden = _showAll
                    ? 0
                    : hiddenByMode(
                        list,
                        query: _search.text,
                        category: _category,
                        mode: mode,
                      );
                final t = list.where((x) => x.id == _selected).firstOrNull;
                return Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    TextField(
                      key: const ValueKey('template-search'),
                      controller: _search,
                      decoration: const InputDecoration(
                        isDense: true,
                        prefixIcon: Icon(Icons.search_rounded),
                        hintText: 'Search templates',
                      ),
                      onChanged: (_) => setState(() {}),
                    ),
                    const SizedBox(height: 8),
                    Wrap(
                      spacing: 8,
                      runSpacing: 4,
                      children: [
                        ChoiceChip(
                          key: const ValueKey('template-cat-all'),
                          label: const Text('All'),
                          selected: _category == null,
                          onSelected: (_) => setState(() => _category = null),
                        ),
                        for (final c in templateCategories(list))
                          ChoiceChip(
                            key: ValueKey('template-cat-$c'),
                            label: Text(c),
                            selected: _category == c,
                            onSelected: (_) => setState(
                              () => _category = _category == c ? null : c,
                            ),
                          ),
                      ],
                    ),
                    if (mode != StudioMode.all && (hidden > 0 || _showAll))
                      Align(
                        alignment: Alignment.centerLeft,
                        child: TextButton(
                          key: const ValueKey('template-show-all'),
                          onPressed: () => setState(() => _showAll = !_showAll),
                          child: Text(
                            _showAll
                                ? 'Only templates for ${mode.label}'
                                : 'Showing templates for ${mode.label}. Show $hidden more',
                          ),
                        ),
                      ),
                    const SizedBox(height: 8),
                    if (shown.isEmpty)
                      const WdsEmptyState(
                        icon: Icons.search_off_rounded,
                        title: 'No template matches',
                        description: 'Clear the search or the category.',
                      )
                    else
                      Wrap(
                        spacing: 10,
                        runSpacing: 10,
                        children: [
                          for (final x in shown) _card(x, x.id == _selected),
                        ],
                      ),
                    if (t != null) ..._form(t),
                  ],
                );
              },
            ),
          ],
        ),
      ),
    );
  }

  Widget _card(TemplateInfo x, bool selected) {
    final scheme = Theme.of(context).colorScheme;
    return SizedBox(
      width: 280,
      child: Semantics(
        button: true,
        selected: selected,
        label: x.name,
        child: InkWell(
          key: ValueKey('template-${x.id}'),
          borderRadius: BorderRadius.circular(12),
          onTap: () => _select(x),
          child: Container(
            padding: const EdgeInsets.all(12),
            decoration: BoxDecoration(
              borderRadius: BorderRadius.circular(12),
              border: Border.all(
                color: selected ? scheme.primary : scheme.outlineVariant,
                width: selected ? 1.6 : 1,
              ),
            ),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  x.name,
                  style: const TextStyle(fontWeight: FontWeight.w700),
                ),
                const SizedBox(height: 4),
                Text(
                  x.description,
                  maxLines: 3,
                  overflow: TextOverflow.ellipsis,
                  style: const TextStyle(fontSize: 12),
                ),
                const SizedBox(height: 8),
                Wrap(
                  spacing: 6,
                  runSpacing: 4,
                  children: [
                    WdsBadge(label: templateCategory(x), dense: true),
                    if (x.secrets.isNotEmpty)
                      WdsBadge(
                        label:
                            '${x.secrets.length} secret${x.secrets.length == 1 ? '' : 's'}',
                        tone: WdsBadgeTone.warning,
                        dense: true,
                        icon: Icons.key_rounded,
                      ),
                    WdsBadge(
                      label:
                          '${x.params.length} option${x.params.length == 1 ? '' : 's'}',
                      dense: true,
                    ),
                  ],
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }

  List<Widget> _form(TemplateInfo t) {
    final problems = t.problems(_values());
    return [
      const SizedBox(height: 12),
      Text(t.description),
      if (t.secrets.isNotEmpty) ...[
        const SizedBox(height: 6),
        Text(
          'Needs the secrets: ${t.secrets.join(', ')} (names only; set them under Secrets).',
          style: const TextStyle(fontSize: 12),
        ),
      ],
      const SizedBox(height: 8),
      Wrap(
        spacing: 12,
        runSpacing: 8,
        children: [
          for (final p in t.params.where((p) => !p.isFlag))
            SizedBox(
              width: 260,
              child: TextField(
                controller: _text[p.name],
                decoration: InputDecoration(
                  labelText: p.required ? '${p.name} *' : p.name,
                  helperText: p.description,
                  helperMaxLines: 3,
                  errorText: problems[p.name],
                  isDense: true,
                ),
                onChanged: (_) => setState(() {}),
              ),
            ),
        ],
      ),
      for (final p in t.params.where((p) => p.isFlag))
        SwitchListTile(
          dense: true,
          contentPadding: EdgeInsets.zero,
          title: Text(p.name),
          subtitle: Text(p.description),
          value: _flags[p.name] ?? false,
          onChanged: (v) => setState(() => _flags[p.name] = v),
        ),
      const SizedBox(height: 8),
      Row(
        children: [
          WdsButton(
            label: 'Check',
            variant: WdsButtonVariant.secondary,
            onPressed: _busy || problems.isNotEmpty
                ? null
                : () => _run(t, dry: true),
          ),
          const SizedBox(width: 8),
          WdsButton(
            label: 'Create project',
            icon: Icons.add_rounded,
            onPressed: _busy || problems.isNotEmpty
                ? null
                : () => _run(t, dry: false),
          ),
        ],
      ),
      if (_report != null) ...[
        const SizedBox(height: 8),
        ReportView(report: _report!),
      ],
    ];
  }
}
