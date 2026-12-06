import 'dart:convert';

import 'package:material_ui/material_ui.dart';
import 'package:wy_core/utils/utils.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:wds/components/page_header.dart';
import 'package:wds/components/panel_section_label.dart';
import 'package:wds/components/wds_surface.dart';
import 'package:wds/show_toast.dart';

import '../../providers/api_config_provider.dart';
import '../../providers/repository_provider.dart';
import '../api/api_client.dart';
import 'package:wy_schema/wy_schema.dart';
import '../projects/provider/project_provider.dart';
import '../release/models/import_export.dart';
import '../release/models/release_form.dart';
import '../release/models/release_plan.dart';
import '../release/services/release_service.dart';

import '../release/widgets/report_view.dart';
import '../release/widgets/template_gallery.dart';

/// Move a project between environments: export it as a bundle (definitions, triggers, settings; never a secret value), and
/// import one with a dry run first. Importing never starts anything: triggers arrive disabled.
class WorkspaceScreen extends ConsumerStatefulWidget {
  const WorkspaceScreen({super.key});

  @override
  ConsumerState<WorkspaceScreen> createState() => _WorkspaceScreenState();
}

class _WorkspaceScreenState extends ConsumerState<WorkspaceScreen> {
  String? _exportProject;
  bool _withTenantConfig = false;
  final _only = TextEditingController();
  final _bundleText = TextEditingController();
  ImportOptions _options = const ImportOptions();
  ImportOptions? _checkedWith;
  String? _checkedText;
  ImportReport? _report;
  String? _error;
  bool _busy = false;
  ReleaseForm _release = const ReleaseForm();
  ReleasePlan? _plan;
  String? _planError;

  @override
  void dispose() {
    _bundleText.dispose();
    _only.dispose();
    super.dispose();
  }

  Future<void> _export() async {
    final id = _exportProject;
    if (id == null) return;
    setState(() => _busy = true);
    try {
      final only = parseSelectors(_only.text);
      final b = await ref.read(repositoryProvider).exportProject(id,
          includeTenantConfig: _withTenantConfig, only: only);
      if (mounted && !selectionHonoured(b, only)) {
        showToast(context,
            'This server ignored the selection: the bundle holds everything.',
            isError: true);
      }
      final text = const JsonEncoder.withIndent('  ').convert(b);
      if (!mounted) return;
      await showDialog<void>(
        context: context,
        builder: (ctx) => AlertDialog(
          title: const Text('Bundle'),
          content: SizedBox(
              width: 640,
              height: 420,
              child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(bundleDigest(b), style: const TextStyle(fontSize: 12)),
                    const SizedBox(height: 8),
                    Expanded(
                        child: SingleChildScrollView(
                            child: SelectableText(text,
                                style: const TextStyle(
                                    fontFamily: 'monospace', fontSize: 11)))),
                  ])),
          actions: [
            TextButton(
              onPressed: () async {
                await Clipboard.setData(ClipboardData(text: text));
                if (ctx.mounted) {
                  showToast(ctx, 'Copied. It holds no secret values.');
                }
              },
              child: const Text('Copy'),
            ),
            TextButton(
                onPressed: () => Navigator.pop(ctx),
                child: const Text('Close')),
          ],
        ),
      );
    } catch (e) {
      if (mounted) showToast(context, errText(e), isError: true);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _planRelease() async {
    final id = _exportProject;
    if (id == null) return;
    final problem = _release.problem;
    if (problem != null) {
      setState(() {
        _plan = null;
        _planError = problem;
      });
      return;
    }
    setState(() {
      _busy = true;
      _planError = null;
    });
    try {
      final plan = await ref.read(repositoryProvider).planRelease(id, _release);
      if (mounted) setState(() => _plan = plan);
    } catch (e) {
      if (mounted) {
        setState(() {
          _plan = null;
          _planError = errText(e);
        });
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  /// What the pasted bundle holds, or null when it is not one (the check below says why). Parsed when the text changes, not on every build.
  String? _summary;

  static String? _summaryOf(String text) {
    if (text.trim().isEmpty) return null;
    try {
      final v = jsonDecode(text);
      return v is Map<String, dynamic> && looksLikeBundle(v)
          ? bundleDigest(v)
          : null;
    } catch (_) {
      return null;
    }
  }

  Map<String, dynamic>? _parse() {
    try {
      final v = jsonDecode(_bundleText.text);
      if (v is Map<String, dynamic> && looksLikeBundle(v)) return v;
      setState(() => _error = 'This is not a Wayang workspace bundle.');
    } catch (_) {
      setState(() => _error = 'This is not valid JSON.');
    }
    return null;
  }

  Future<void> _run({required bool dry}) async {
    setState(() => _error = null);
    if (!dry) {
      final warnings = applyWarnings(_options);
      if (warnings.isNotEmpty) {
        final ok = await showDialog<bool>(
          context: context,
          builder: (ctx) => AlertDialog(
            title: const Text('Apply this import?'),
            content: Text(warnings.join('\\n')),
            actions: [
              TextButton(
                onPressed: () => Navigator.pop(ctx, false),
                child: const Text('Cancel'),
              ),
              FilledButton(
                onPressed: () => Navigator.pop(ctx, true),
                child: const Text('Apply'),
              ),
            ],
          ),
        ) ?? false;
        if (!ok || !mounted) return;
      }
    }
    final bundle = _parse();
    if (bundle == null) return;
    setState(() => _busy = true);
    try {
      final opts = _options.copyWith(dryRun: dry);
      final r = await ref.read(repositoryProvider).importBundle(bundle, opts);
      if (!mounted) return;
      setState(() {
        _report = r;
        _checkedWith = dry ? opts : null;
        _checkedText = dry ? _bundleText.text : null;
      });
      if (!dry) {
        ref.invalidate(projectsProvider);
        if (r.ok) {
          showToast(context,
              'Imported. Triggers are disabled until you enable them.');
        }
      }
    } catch (e) {
      if (mounted) setState(() => _error = errText(e));
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  /// Apply is offered only for exactly what was checked: same text, same options.
  bool get _canApply =>
      _report?.canApply == true &&
      _checkedWith != null &&
      _checkedWith!.sameAs(_options) &&
      _checkedText == _bundleText.text;

  @override
  Widget build(BuildContext context) {
    final projects = ref.watch(projectsProvider);
    final list = projects.value ?? const <Project>[];
    return Padding(
      padding: const EdgeInsets.all(20),
      child: ListView(
        children: [
          const WdsPageHeader(
            title: 'Workspace',
            description:
                'Export a project as a bundle and import one, with a dry run first. Secret values never travel in a bundle.',
          ),
          const SizedBox(height: 16),
          WdsSurface(
            padding: EdgeInsets.zero,
            child: Padding(
              padding: const EdgeInsets.all(16),
              child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    const Text('Export',
                        style: TextStyle(fontWeight: FontWeight.w700)),
                    const SizedBox(height: 8),
                    Wrap(
                      spacing: 12,
                      runSpacing: 8,
                      crossAxisAlignment: WrapCrossAlignment.center,
                      children: [
                        DropdownButton<String>(
                          hint: const Text('Project'),
                          value: list.any((p) => p.id == _exportProject)
                              ? _exportProject
                              : null,
                          items: [
                            for (final p in list)
                              DropdownMenuItem(value: p.id, child: Text(p.name))
                          ],
                          onChanged: (v) => setState(() {
                            _exportProject = v;
                            _plan = null;
                            _planError = null;
                          }),
                        ),
                        Row(mainAxisSize: MainAxisSize.min, children: [
                          Checkbox(
                              value: _withTenantConfig,
                              onChanged: (v) => setState(
                                  () => _withTenantConfig = v ?? false)),
                          const Text('include tenant-wide settings'),
                        ]),
                        WdsButton(
                            label: 'Export',
                            icon: Icons.download_outlined,
                            onPressed: _busy || _exportProject == null
                                ? null
                                : _export),
                      ],
                    ),
                    const SizedBox(height: 8),
                    TextField(
                      controller: _only,
                      decoration: const InputDecoration(
                        isDense: true,
                        labelText: 'Only these definitions (optional)',
                        hintText: 'process:orders, decision:risk',
                        helperText:
                            'Leave empty for everything. A definition they refer to is not added for you.',
                      ),
                    ),
                  ]),
            ),
          ),
          const SizedBox(height: 12),
          _releaseCard(),
          const SizedBox(height: 12),
          _templateCard(),
          const SizedBox(height: 12),
          TemplateGallery(onCreated: () => ref.invalidate(projectsProvider)),
          const SizedBox(height: 12),
          WdsSurface(
            padding: EdgeInsets.zero,
            child: Padding(
              padding: const EdgeInsets.all(16),
              child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    const Text('Import',
                        style: TextStyle(fontWeight: FontWeight.w700)),
                    const SizedBox(height: 8),
                    TextField(
                      controller: _bundleText,
                      minLines: 4,
                      maxLines: 10,
                      style: const TextStyle(
                          fontFamily: 'monospace', fontSize: 11),
                      decoration: InputDecoration(
                          hintText: 'Paste a bundle here', errorText: _error),
                      onChanged: (_) => setState(
                          () => _summary = _summaryOf(_bundleText.text)),
                    ),
                    if (_summary != null)
                      Padding(
                          padding: const EdgeInsets.only(top: 6),
                          child: Text(_summary!,
                              style: const TextStyle(fontSize: 12))),
                    const SizedBox(height: 10),
                    Wrap(
                        spacing: 14,
                        runSpacing: 6,
                        crossAxisAlignment: WrapCrossAlignment.center,
                        children: [
                          DropdownButton<String?>(
                            value:
                                list.any((p) => p.id == _options.targetProject)
                                    ? _options.targetProject
                                    : null,
                            items: [
                              const DropdownMenuItem<String?>(
                                  value: null,
                                  child: Text('Into a new project')),
                              for (final p in list)
                                DropdownMenuItem<String?>(
                                    value: p.id, child: Text('Into ${p.name}')),
                            ],
                            onChanged: (v) => setState(() =>
                                _options = _options.copyWith(targetProject: v)),
                          ),
                          DropdownButton<String>(
                            value: _options.onConflict,
                            items: [
                              for (final m in ImportOptions.conflictModes)
                                DropdownMenuItem(
                                    value: m, child: Text('If it exists: $m'))
                            ],
                            onChanged: (v) => setState(() =>
                                _options = _options.copyWith(onConflict: v)),
                          ),
                          _check('publish', _options.publish,
                              (v) => _options = _options.copyWith(publish: v)),
                          _check('triggers', _options.triggers,
                              (v) => _options = _options.copyWith(triggers: v)),
                          _check(
                              'project settings',
                              _options.projectConfig,
                              (v) => _options =
                                  _options.copyWith(projectConfig: v)),
                          _check(
                              'tenant settings',
                              _options.tenantConfig,
                              (v) => _options =
                                  _options.copyWith(tenantConfig: v)),
                          _check(
                              'accept unsigned',
                              _options.allowUnsigned,
                              (v) => _options =
                                  _options.copyWith(allowUnsigned: v)),
                        ]),
                    const SizedBox(height: 10),
                    Row(children: [
                      WdsButton(
                          label: 'Check (dry run)',
                          variant: WdsButtonVariant.secondary,
                          onPressed: _busy || _bundleText.text.trim().isEmpty
                              ? null
                              : () => _run(dry: true)),
                      const SizedBox(width: 8),
                      WdsButton(
                          label: 'Apply',
                          icon: Icons.publish_outlined,
                          onPressed: _busy || !_canApply
                              ? null
                              : () => _run(dry: false)),
                    ]),
                    if (_report != null) ...[
                      const SizedBox(height: 12),
                      ReportView(report: _report!)
                    ],
                  ]),
            ),
          ),
        ],
      ),
    );
  }

  final _tplChat = TextEditingController();
  final _tplModel = TextEditingController(text: 'openai/gpt-4o-mini');
  final _tplPersona = TextEditingController();
  final _tplName = TextEditingController(text: 'Personal assistant');
  final _tplLookup = TextEditingController();
  final _tplLookupDesc = TextEditingController();
  final _tplLookupSecret = TextEditingController();
  final _tplTopic = TextEditingController();
  final _tplCron = TextEditingController(text: '0 8 * * 1-5');
  final _tplZone = TextEditingController(text: 'UTC');
  bool _tplSlack = false;
  bool _tplBrief = false;
  bool _tplCalendar = false;
  bool _tplWebSearch = false;
  bool _tplNotes = false;
  bool _tplImages = false;
  bool _tplVoice = false;
  bool _tplSpeak = false;
  final _tplImageModel = TextEditingController(text: 'gpt-image-1');
  final _tplEmail = TextEditingController();
  final _tplMemory = TextEditingController(text: '10');
  final _tplCalConn = TextEditingController(text: 'google');
  ImportReport? _tplReport;

  Future<void> _createFromTemplate({required bool dry}) async {
    setState(() => _busy = true);
    try {
      final r = await ref.read(repositoryProvider).instantiateTemplate(
          _tplBrief
              ? (_tplSlack ? 'daily-brief-slack' : 'daily-brief-telegram')
              : (_tplSlack ? 'assistant-slack' : 'assistant-telegram'),
          {
            _tplSlack ? 'channelId' : 'chatId': _tplChat.text.trim(),
            'model': _tplModel.text.trim(),
            'persona': _tplPersona.text.trim(),
            'lookupUrl': _tplLookup.text.trim(),
            'lookupDescription': _tplLookupDesc.text.trim(),
            'lookupSecret': _tplLookupSecret.text.trim(),
            'name': _tplName.text.trim(),
            if (!_tplBrief && _tplCalendar) ...{
              'calendar': 'true',
              'calendarConnection': _tplCalConn.text.trim()
            },
            if (!_tplBrief && _tplWebSearch) 'webSearch': 'true',
            if (!_tplBrief && _tplNotes) 'notes': 'true',
            if (!_tplBrief && _tplImages) ...{
              'images': 'true',
              'imageModel': _tplImageModel.text.trim()
            },
            if (!_tplBrief && !_tplSlack && _tplVoice) ...{
              'voice': 'true',
              if (_tplSpeak) 'speak': 'true'
            },
            if (!_tplBrief && _tplEmail.text.trim().isNotEmpty)
              'emailRecipients': _tplEmail.text.trim(),
            if (!_tplBrief) 'memoryTurns': _tplMemory.text.trim(),
            if (_tplBrief) ...{
              'topic': _tplTopic.text.trim(),
              'cron': _tplCron.text.trim(),
              'timezone': _tplZone.text.trim()
            },
          },
          dryRun: dry);
      if (!mounted) return;
      setState(() => _tplReport = r);
      if (!dry) {
        ref.invalidate(projectsProvider);
        if (r.ok && _tplBrief) {
          showToast(context,
              'Created. The schedule is off: set ${_tplSlack ? 'SLACK_BOT_TOKEN' : 'TELEGRAM_TOKEN'} under Secrets, then enable it.');
        } else if (r.ok) {
          showToast(
              context,
              _tplSlack
                  ? 'Created. The Slack trigger is off: set SLACK_BOT_TOKEN and SLACK_SIGNING_SECRET under Secrets, then enable it.'
                  : 'Created. The Telegram trigger is off: set TELEGRAM_TOKEN under Secrets, then enable it.');
        }
      }
    } catch (e) {
      if (mounted) setState(() => _tplReport = null);
      if (mounted) showToast(context, errText(e), isError: true);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Widget _templateCard() {
    final idKey = _tplSlack ? 'channelId' : 'chatId';
    final fields = {
      idKey: _tplChat,
      'model': _tplModel,
      'persona': _tplPersona,
      'name': _tplName,
      'lookupUrl': _tplLookup,
      'lookupDescription': _tplLookupDesc,
      'lookupSecret': _tplLookupSecret,
      if (_tplBrief) ...{'cron': _tplCron, 'timezone': _tplZone},
      if (!_tplBrief && _tplCalendar) 'calendarConnection': _tplCalConn,
      if (!_tplBrief && _tplImages) 'imageModel': _tplImageModel,
      if (!_tplBrief) ...{
        'memoryTurns': _tplMemory,
        'emailRecipients': _tplEmail
      }
    };
    final ok = fields.entries
            .every((e) => assistantFieldProblem(e.key, e.value.text) == null) &&
        (!_tplBrief || assistantFieldProblem('topic', _tplTopic.text) == null);
    Widget field(String key, String label, TextEditingController c,
            {int lines = 1}) =>
        SizedBox(
          width: 260,
          child: TextField(
            controller: c,
            maxLines: lines,
            decoration: InputDecoration(
                labelText: label,
                errorText: c.text.isEmpty && key != 'name' && key != 'topic'
                    ? null
                    : assistantFieldProblem(key, c.text),
                isDense: true),
            onChanged: (_) => setState(() {}),
          ),
        );
    return WdsSurface(
      padding: EdgeInsets.zero,
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
          Text(
              'Start from a template: ${_tplBrief ? 'daily brief' : 'personal assistant'} on ${_tplSlack ? 'Slack' : 'Telegram'}',
              style: const TextStyle(fontWeight: FontWeight.w700)),
          const SizedBox(height: 6),
          SegmentedButton<bool>(
            segments: const [
              ButtonSegment(value: false, label: Text('Telegram')),
              ButtonSegment(value: true, label: Text('Slack'))
            ],
            selected: {_tplSlack},
            onSelectionChanged: (v) => setState(() {
              _tplSlack = v.first;
              _tplChat.clear();
              _tplReport = null;
            }),
          ),
          SwitchListTile(
            dense: true,
            contentPadding: EdgeInsets.zero,
            title: const Text('Daily brief on a schedule instead of replies'),
            value: _tplBrief,
            onChanged: (v) => setState(() {
              _tplBrief = v;
              _tplReport = null;
            }),
          ),
          if (!_tplBrief)
            SwitchListTile(
              dense: true,
              contentPadding: EdgeInsets.zero,
              title: const Text(
                  'Google Calendar: read events, propose new ones (created only after you answer yes in the chat)'),
              value: _tplCalendar,
              onChanged: (v) => setState(() {
                _tplCalendar = v;
                _tplReport = null;
              }),
            ),
          if (!_tplBrief)
            SwitchListTile(
              dense: true,
              contentPadding: EdgeInsets.zero,
              title: const Text(
                  'Web search (Brave Search API; needs the secret BRAVE_API_KEY; results are treated as untrusted)'),
              value: _tplWebSearch,
              onChanged: (v) => setState(() {
                _tplWebSearch = v;
                _tplReport = null;
              }),
            ),
          if (!_tplBrief)
            SwitchListTile(
              dense: true,
              contentPadding: EdgeInsets.zero,
              title: const Text(
                  'Private notebook: save, list, search notes (delete only after you approve)'),
              value: _tplNotes,
              onChanged: (v) => setState(() {
                _tplNotes = v;
                _tplReport = null;
              }),
            ),
          if (!_tplBrief)
            SwitchListTile(
              dense: true,
              contentPadding: EdgeInsets.zero,
              title: const Text(
                  'Draw pictures and send them to the chat (needs the secret IMAGE_API_KEY and the multimodal module)'),
              value: _tplImages,
              onChanged: (v) => setState(() {
                _tplImages = v;
                _tplReport = null;
              }),
            ),
          if (!_tplBrief && !_tplSlack)
            SwitchListTile(
              dense: true,
              contentPadding: EdgeInsets.zero,
              title: const Text(
                  'Understand voice notes (needs the secret OPENAI_API_KEY and the multimodal module)'),
              value: _tplVoice,
              onChanged: (v) => setState(() {
                _tplVoice = v;
                _tplReport = null;
                if (!v) _tplSpeak = false;
              }),
            ),
          if (!_tplBrief && !_tplSlack && _tplVoice)
            SwitchListTile(
              dense: true,
              contentPadding: EdgeInsets.zero,
              title: const Text(
                  'Answer voice notes by voice (text to speech, secret OPENAI_API_KEY)'),
              value: _tplSpeak,
              onChanged: (v) => setState(() {
                _tplSpeak = v;
                _tplReport = null;
              }),
            ),
          const SizedBox(height: 4),
          Text(_tplBrief
              ? 'An agent writes a short brief on a cron schedule and sends it to you. A run missed while the release was down is skipped, not sent late. The schedule is created switched off.'
              : 'An agent drafts replies; a decision table keeps anything about money, passwords or deleting, or any reply with a link, for your approval. '
                  'The trigger is created switched off.'),
          const SizedBox(height: 10),
          Wrap(spacing: 12, runSpacing: 10, children: [
            field(
                idKey,
                _tplSlack ? 'Slack channel or DM id' : 'Your Telegram chat id',
                _tplChat),
            field('model', 'Model (provider/model)', _tplModel),
            field('name', 'Project name', _tplName),
            field('persona', 'Persona (optional)', _tplPersona),
            if (!_tplBrief)
              field('memoryTurns', 'Remembered exchanges per chat (0 to 30)',
                  _tplMemory),
            field('lookupUrl', 'Read-only lookup address (optional, https)',
                _tplLookup),
            field('lookupDescription', 'What that address answers (optional)',
                _tplLookupDesc),
            field(
                'lookupSecret',
                'Secret name sent as a bearer token (optional)',
                _tplLookupSecret),
            if (!_tplBrief && _tplCalendar)
              field('calendarConnection', 'Google OAuth connection id',
                  _tplCalConn),
            if (!_tplBrief && _tplImages)
              field('imageModel', 'Image model', _tplImageModel),
            if (!_tplBrief)
              field(
                  'emailRecipients',
                  'Addresses the assistant may email (optional, comma-separated; sent only after you answer yes)',
                  _tplEmail),
            if (_tplBrief) ...[
              field('topic', 'What the brief covers', _tplTopic),
              field('cron', 'Cron (minute hour day month weekday)', _tplCron),
              field('timezone', 'Time zone, e.g. Asia/Jakarta', _tplZone),
            ],
          ]),
          const SizedBox(height: 10),
          Row(children: [
            WdsButton(
                label: 'Check',
                variant: WdsButtonVariant.secondary,
                onPressed: _busy || !ok || _tplChat.text.trim().isEmpty
                    ? null
                    : () => _createFromTemplate(dry: true)),
            const SizedBox(width: 8),
            WdsButton(
                label: 'Create project',
                icon: Icons.add_rounded,
                onPressed: _busy || !ok || _tplChat.text.trim().isEmpty
                    ? null
                    : () => _createFromTemplate(dry: false)),
          ]),
          if (_tplReport != null) ...[
            const SizedBox(height: 12),
            ReportView(report: _tplReport!)
          ],
        ]),
      ),
    );
  }

  Widget _releaseCard() {
    final plan = _plan;
    final base = ref.watch(apiConfigProvider).baseUrl;
    Widget field(String label, String value, void Function(String) set,
            {double width = 170}) =>
        SizedBox(
          width: width,
          child: TextFormField(
            initialValue: value,
            decoration: InputDecoration(labelText: label, isDense: true),
            onChanged: (v) => setState(() {
              set(v.trim());
              _plan = null;
            }),
          ),
        );
    Widget lines(String title, List<String> xs) => xs.isEmpty
        ? const SizedBox.shrink()
        : Padding(
            padding: const EdgeInsets.only(top: 8),
            child:
                Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
              Text(title, style: const TextStyle(fontWeight: FontWeight.w700)),
              for (final x in xs)
                Text('• $x', style: const TextStyle(fontSize: 12)),
            ]),
          );
    String referenceLabel(dynamic value) {
      final item = asMap(value);
      final from = '${item['fromKind'] ?? 'definition'}:${item['from'] ?? '?'}';
      final to = '${item['toKind'] ?? 'target'}:${item['to'] ?? '?'}';
      final type = item['type'] == null ? '' : ' (${item['type']})';
      return '$from → $to$type';
    }

    String componentEdgeLabel(dynamic value) {
      final item = asMap(value);
      return '${item['from'] ?? '?'} → ${item['to'] ?? '?'}'
          '${item['version'] == null ? '' : ' @ ${item['version']}'}';
    }

    String definitionLabel(dynamic value) {
      final item = asMap(value);
      final roots = asList(item['componentRoots']).map((x) => '$x').toList();
      return '${item['kind'] ?? 'DEFINITION'}:${item['id'] ?? '?'}'
          '${roots.isEmpty ? '' : ' · roots: ${roots.join(', ')}'}';
    }

    return WdsSurface(
      padding: EdgeInsets.zero,
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
          const Text('Release', style: TextStyle(fontWeight: FontWeight.w700)),
          const SizedBox(height: 4),
          const Text(
            'Turn the published versions of the project selected above into a project that runs without this server: a command-line program or an HTTP service '
            'that depends only on what the workflows use. Drafts, triggers and secret values are never included.',
            style: TextStyle(fontSize: 12),
          ),
          const SizedBox(height: 10),
          Wrap(
              spacing: 12,
              runSpacing: 8,
              crossAxisAlignment: WrapCrossAlignment.center,
              children: [
                DropdownButton<String>(
                  value: _release.target,
                  items: [
                    for (final t in ReleaseForm.targets)
                      DropdownMenuItem(
                          value: t,
                          child: Text(switch (t) {
                            'SERVICE' => 'HTTP service',
                            'GAMELAN' => 'Durable service (Gamelan)',
                            _ => 'Standalone program'
                          }))
                  ],
                  onChanged: (v) => setState(() {
                    _release = _release.copyWith(target: v);
                    _plan = null;
                  }),
                ),
                DropdownButton<String>(
                  value: _release.profile,
                  items: [
                    for (final p in ReleaseForm.profiles)
                      DropdownMenuItem(value: p, child: Text('Profile: $p'))
                  ],
                  onChanged: (v) => setState(() {
                    _release = _release.copyWith(profile: v);
                    _plan = null;
                  }),
                ),
                field('groupId', _release.groupId,
                    (v) => _release = _release.copyWith(groupId: v)),
                field('artifactId (optional)', _release.artifactId,
                    (v) => _release = _release.copyWith(artifactId: v)),
                field('version', _release.version,
                    (v) => _release = _release.copyWith(version: v),
                    width: 110),
                field('package (optional)', _release.packageName,
                    (v) => _release = _release.copyWith(packageName: v)),
                field(
                    'port',
                    '${_release.port}',
                    (v) => _release =
                        _release.copyWith(port: int.tryParse(v) ?? 0),
                    width: 80),
              ]),
          const SizedBox(height: 10),
          Row(children: [
            WdsButton(
                label: 'Plan release',
                variant: WdsButtonVariant.secondary,
                onPressed:
                    _busy || _exportProject == null ? null : _planRelease),
            const SizedBox(width: 10),
            if (_exportProject == null)
              const Text('Pick a project in Export above.',
                  style: TextStyle(fontSize: 12)),
          ]),
          if (_planError != null)
            Padding(
                padding: const EdgeInsets.only(top: 8),
                child: Text(_planError!,
                    style: TextStyle(
                        color: Theme.of(context).colorScheme.error,
                        fontSize: 12))),
          if (plan != null) ...[
            const SizedBox(height: 10),
            Text(plan.summary,
                style: const TextStyle(fontWeight: FontWeight.w600)),
            lines('Resolved runtime components', plan.components),
            lines('Published definitions and their component roots', [
              for (final item in plan.graphDefinitions) definitionLabel(item)
            ]),
            lines('Definition dependencies', [
              for (final item in plan.definitionReferences) referenceLabel(item)
            ]),
            lines('External capabilities and infrastructure', [
              for (final item in plan.externalReferences) referenceLabel(item)
            ]),
            lines('Component dependency edges', [
              for (final item in plan.componentEdges) componentEdgeLabel(item)
            ]),
            lines('Secrets to provide at run time (WAYANG_SECRET_<NAME>)',
                plan.requiredSecrets),
            lines(
                'Settings (WAYANG_CONFIG_<NAME>, bundled value is the default)',
                plan.requiredConfig),
            lines('Know before you deploy', plan.notes),
            const SizedBox(height: 10),
            const Text('Download',
                style: TextStyle(fontWeight: FontWeight.w700)),
            const Text(
                'Run this in a shell where WAYANG_TOKEN holds your API token:',
                style: TextStyle(fontSize: 12)),
            Row(children: [
              Expanded(
                child: SelectableText(
                    releaseDownloadCommand(
                        base, _exportProject ?? '', _release, plan.zipName),
                    style:
                        const TextStyle(fontFamily: 'monospace', fontSize: 11)),
              ),
              WdsButton(
                label: 'Copy command',
                variant: WdsButtonVariant.tertiary,
                onPressed: () async {
                  await Clipboard.setData(ClipboardData(
                      text: releaseDownloadCommand(
                          base, _exportProject ?? '', _release, plan.zipName)));
                  if (mounted) {
                    showToast(context, 'Copied. The command holds no token.');
                  }
                },
              ),
            ]),
          ],
        ]),
      ),
    );
  }

  Widget _check(String label, bool value, void Function(bool) set) =>
      Row(mainAxisSize: MainAxisSize.min, children: [
        Checkbox(
            value: value, onChanged: (v) => setState(() => set(v ?? false))),
        Text(label),
      ]);
}
