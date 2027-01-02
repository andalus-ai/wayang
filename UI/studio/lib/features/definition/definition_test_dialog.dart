import 'dart:convert';

import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:wy_core/wy_core.dart';

import 'package:wy_core/theme/theme.dart';
import 'package:wy_network/api/api_client.dart' show errText;
import 'package:wy_schema/definitions/definition/definition_kind.dart';
import 'package:wy_studio_core/providers/repository_provider.dart';
import 'package:wy_studio_runs/runs/test_run.dart';

const _pretty = JsonEncoder.withIndent('  ');

/// Test run of one saved pipeline or agent draft against mocks only: asks for the message (pipeline) or the prompt variables and a canned
/// model reply (agent), runs it on the server and shows the result in the same dialog. Nothing is stored or sent.
Future<void> showDefinitionTestDialog(
  BuildContext context, {
  required DefinitionKind kind,
  required String id,
}) {
  assert(kind == DefinitionKind.pipeline || kind == DefinitionKind.agent);
  return showDialog<void>(
    context: context,
    builder: (_) => _DefinitionTestDialog(kind: kind, id: id),
  );
}

class _DefinitionTestDialog extends ConsumerStatefulWidget {
  const _DefinitionTestDialog({required this.kind, required this.id});
  final DefinitionKind kind;
  final String id;

  @override
  ConsumerState<_DefinitionTestDialog> createState() =>
      _DefinitionTestDialogState();
}

class _DefinitionTestDialogState extends ConsumerState<_DefinitionTestDialog> {
  final _first = TextEditingController(text: '{}');
  final _second = TextEditingController();
  String? _firstError, _secondError, _failure;
  bool _busy = false;
  TestRunResult? _result;

  bool get _pipeline => widget.kind == DefinitionKind.pipeline;

  @override
  void dispose() {
    _first.dispose();
    _second.dispose();
    super.dispose();
  }

  Future<void> _run() async {
    Map<String, dynamic> body;
    if (_pipeline) {
      Object? message;
      final t = _first.text.trim();
      try {
        message = t.isEmpty ? <String, dynamic>{} : jsonDecode(t);
        _firstError = null;
      } on FormatException catch (e) {
        setState(() => _firstError = 'Not valid JSON: ${e.message}');
        return;
      }
      final connectors = parseJsonObject(_second.text);
      setState(() => _secondError = connectors.error);
      if (connectors.error != null) return;
      body = pipelineTestBody(
        pipelineId: widget.id,
        message: message,
        connectors: connectors.value!,
      );
    } else {
      final input = parseJsonObject(_first.text);
      setState(() => _firstError = input.error);
      if (input.error != null) return;
      body = agentTestBody(
        agentId: widget.id,
        input: input.value!,
        reply: _second.text,
      );
    }
    setState(() {
      _busy = true;
      _failure = null;
    });
    try {
      final result = await ref.read(repositoryProvider).testRun(body);
      if (mounted) setState(() => _result = result);
    } catch (e) {
      if (mounted) setState(() => _failure = errText(e));
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Widget _field(
    String key,
    String label,
    String hint,
    TextEditingController c,
    String? error, {
    int lines = 3,
  }) =>
      Padding(
        padding: const EdgeInsets.only(top: 12),
        child: TextField(
          key: ValueKey(key),
          controller: c,
          minLines: lines,
          maxLines: 8,
          style: const TextStyle(fontFamily: 'monospace', fontSize: 12),
          decoration: InputDecoration(
            labelText: label,
            hintText: hint,
            errorText: error,
            border: const OutlineInputBorder(),
          ),
        ),
      );

  Widget _form() => Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(
            _pipeline
                ? 'Sends one message through the saved draft with every connector replaced by a mock: nothing is sent or stored and no secret is '
                    'read. It checks routing, filters and mappings, not that a real connector or credential works.'
                : 'Renders the saved draft\'s prompt and shows what the agent would be asked. The model is replaced by a canned reply and no tool '
                    'is called, so this checks the prompt and the wiring, not what a real model would do.',
            style: const TextStyle(fontSize: 12.5),
          ),
          if (_pipeline) ...[
            _field(
              'def-test-first',
              'Message body (JSON)',
              '{"orderId": 7, "amount": 1200}',
              _first,
              _firstError,
            ),
            _field(
              'def-test-second',
              'Connector responses (optional)',
              '{"slack": {"ok": true}}',
              _second,
              _secondError,
              lines: 2,
            ),
          ] else ...[
            _field(
              'def-test-first',
              'Input variables (JSON object)',
              '{"topic": "refunds"}',
              _first,
              _firstError,
            ),
            _field(
              'def-test-second',
              'Canned model reply (optional)',
              'The answer the mocked model gives',
              _second,
              _secondError,
              lines: 2,
            ),
          ],
          if (_failure != null)
            Padding(
              padding: const EdgeInsets.only(top: 10),
              child: Text(
                _failure!,
                style: const TextStyle(color: AppColors.danger, fontSize: 12.5),
              ),
            ),
        ],
      );

  Widget _block(String label, String text, {String? key}) => Padding(
        padding: const EdgeInsets.only(top: 12),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(
              label.toUpperCase(),
              style: const TextStyle(
                fontSize: 10.5,
                letterSpacing: 0.6,
                color: AppColors.textMutedDark,
              ),
            ),
            const SizedBox(height: 4),
            Container(
              key: key == null ? null : ValueKey(key),
              width: double.infinity,
              padding: const EdgeInsets.all(8),
              decoration: BoxDecoration(
                border: Border.all(
                  color: AppColors.textMutedDark.withValues(alpha: 0.4),
                ),
                borderRadius: BorderRadius.circular(4),
              ),
              child: SelectableText(
                text,
                style: const TextStyle(fontFamily: 'monospace', fontSize: 11.5),
              ),
            ),
          ],
        ),
      );

  Widget _resultView(TestRunResult r) {
    final failed = r.status != 'COMPLETED';
    return Column(
      mainAxisSize: MainAxisSize.min,
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Row(
          children: [
            Icon(
              failed ? Icons.error_outline : Icons.check_circle_outline,
              size: 16,
              color: failed ? AppColors.danger : AppColors.success,
            ),
            const SizedBox(width: 6),
            Text(
              failed ? 'Ended ${r.status}' : 'Completed',
              key: const ValueKey('def-test-status'),
              style: const TextStyle(fontWeight: FontWeight.w600),
            ),
            const SizedBox(width: 10),
            const Text(
              'Test run · not stored',
              style: TextStyle(fontSize: 11.5, color: AppColors.textMutedDark),
            ),
          ],
        ),
        if (r.error != null)
          Padding(
            padding: const EdgeInsets.only(top: 8),
            child: Text(
              r.error!,
              style: const TextStyle(color: AppColors.danger, fontSize: 12.5),
            ),
          ),
        if (_pipeline) ..._pipelineView(r) else ..._agentView(r),
        if (r.mockedConnectors.isNotEmpty)
          _block('Connectors answered by mocks', r.mockedConnectors.join(', ')),
        for (final n in r.notes)
          Padding(
            padding: const EdgeInsets.only(top: 8),
            child: Text(
              n,
              style: const TextStyle(
                fontSize: 11.5,
                color: AppColors.textMutedDark,
              ),
            ),
          ),
      ],
    );
  }

  List<Widget> _pipelineView(TestRunResult r) {
    final trace = r.pipelineTrace;
    if (trace.isEmpty && r.pipelineMessages.isEmpty) {
      return [
        _block(
          'Result',
          'The pipeline produced no messages.',
          key: 'def-test-empty',
        ),
      ];
    }
    return [
      for (final t in trace)
        _block(
          'Step ${t.index + 1} · ${t.step} · ${t.count} message${t.count == 1 ? '' : 's'}${t.count > t.messages.length ? ' (first ${t.messages.length} shown)' : ''}',
          t.messages.isEmpty
              ? '(none: the step dropped or held the message)'
              : _pretty.convert(t.messages),
          key: 'def-test-step-${t.index}',
        ),
      _block(
        'Messages out (${r.pipelineMessages.length})',
        _pretty.convert(r.pipelineMessages),
        key: 'def-test-out',
      ),
      if (trace.isNotEmpty)
        const Padding(
          padding: EdgeInsets.only(top: 6),
          child: Text(
            'Only top-level steps are listed; steps inside a branch or a loop show as part of their parent.',
            style: TextStyle(fontSize: 11.5, color: AppColors.textMutedDark),
          ),
        ),
    ];
  }

  List<Widget> _agentView(TestRunResult r) => [
        _block(
          'Prompt it would be asked',
          r.agentPrompt ?? '(the agent was never called)',
          key: 'def-test-prompt',
        ),
        _block('Mocked reply', r.agentReply ?? '(none)', key: 'def-test-reply'),
      ];

  @override
  Widget build(BuildContext context) {
    final r = _result;
    return AlertDialog(
      title: Text('Test run · ${widget.id}'),
      content: SizedBox(
        width: 560,
        child: SingleChildScrollView(
          child: r == null ? _form() : _resultView(r),
        ),
      ),
      actions: [
        if (r != null)
          TextButton(
            key: const ValueKey('def-test-again'),
            onPressed: () => setState(() => _result = null),
            child: const Text('Run again'),
          ),
        TextButton(
          onPressed: _busy ? null : () => Navigator.of(context).pop(),
          child: Text(r == null ? 'Cancel' : 'Close'),
        ),
        if (r == null)
          FilledButton(
            key: const ValueKey('def-test-go'),
            onPressed: _busy ? null : _run,
            child: _busy
                ? const SizedBox(
                    width: 16,
                    height: 16,
                    child: CircularProgressIndicator(strokeWidth: 2),
                  )
                : const Text('Run test'),
          ),
      ],
    );
  }
}
