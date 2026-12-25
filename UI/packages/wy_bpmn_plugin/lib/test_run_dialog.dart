import 'dart:convert';

import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import 'bpmn_debug.dart';
import 'provider/bpmn_debug_provider.dart';
import 'provider/debug_provider.dart';

/// Opens the BPMN draft simulation dialog. The host supplies execution through
/// [BpmnDebugPort]; the plugin never calls a host repository or API client.
Future<bool> showTestRunDialog(
  BuildContext context, {
  required String processId,
}) async {
  return await showDialog<bool>(
        context: context,
        builder: (_) => _TestRunDialog(processId: processId),
      ) ==
      true;
}

class _TestRunDialog extends ConsumerStatefulWidget {
  const _TestRunDialog({required this.processId});
  final String processId;

  @override
  ConsumerState<_TestRunDialog> createState() => _TestRunDialogState();
}

class _TestRunDialogState extends ConsumerState<_TestRunDialog> {
  final _input = TextEditingController(text: '{}');
  final _connectors = TextEditingController();
  final _waits = TextEditingController();
  String? _inputError, _connectorsError, _waitsError, _failure;
  bool _busy = false;

  @override
  void dispose() {
    _input.dispose();
    _connectors.dispose();
    _waits.dispose();
    super.dispose();
  }

  Map<String, dynamic>? _parseObject(String source, {bool optional = false}) {
    if (source.trim().isEmpty && optional) return <String, dynamic>{};
    try {
      final decoded = jsonDecode(source);
      if (decoded is Map) return Map<String, dynamic>.from(decoded);
      return null;
    } on FormatException {
      return null;
    } on TypeError {
      return null;
    }
  }

  Future<void> _run() async {
    final input = _parseObject(_input.text);
    final connectors = _parseObject(_connectors.text, optional: true);
    final waits = _parseObject(_waits.text, optional: true);
    setState(() {
      _inputError = input == null ? 'Not valid JSON object' : null;
      _connectorsError =
          connectors == null ? 'Not valid JSON object' : null;
      _waitsError = waits == null ? 'Not valid JSON object' : null;
      _failure = null;
    });
    if (input == null || connectors == null || waits == null) return;

    setState(() => _busy = true);
    try {
      final result = await ref.read(bpmnDebugPortProvider).testRun(
            BpmnTestRunRequest(
              processId: widget.processId,
              input: input,
              connectors: connectors,
              waits: waits,
            ),
          );
      ref.read(bpmnTestRunProvider(widget.processId).notifier).state = result;
      ref.read(bpmnDebugOpenProvider.notifier).state = true;
      if (mounted) Navigator.of(context).pop(true);
    } catch (error) {
      if (mounted) {
        setState(() {
          _busy = false;
          _failure = error is BpmnDebugException
              ? error.message
              : error.toString();
        });
      }
    }
  }

  Widget _field(
    String key,
    String label,
    String hint,
    TextEditingController controller,
    String? error, {
    int lines = 3,
  }) =>
      Padding(
        padding: const EdgeInsets.only(top: 12),
        child: TextField(
          key: ValueKey(key),
          controller: controller,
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

  @override
  Widget build(BuildContext context) {
    return AlertDialog(
      title: const Text('Test run'),
      content: SizedBox(
        width: 520,
        child: SingleChildScrollView(
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              const Text(
                'Runs the saved draft with every connector and agent replaced by a mock: nothing is sent, stored or charged, and no secret is read. Unsaved changes are saved first. It checks routing, conditions and mappings, not that a real connector or credential works.',
                style: TextStyle(fontSize: 12.5),
              ),
              _field('test-run-input', 'Input (JSON object)',
                  '{"amount": 1200}', _input, _inputError),
              _field('test-run-connectors', 'Connector responses (optional)',
                  '{"slack": {"ok": true}}', _connectors, _connectorsError,
                  lines: 2),
              _field('test-run-waits',
                  'Outputs for human tasks and waits, by node id (optional)',
                  '{"approve": {"approved": true}}', _waits, _waitsError,
                  lines: 2),
              if (_failure != null)
                Padding(
                  padding: const EdgeInsets.only(top: 10),
                  child: Text(
                    _failure!,
                    style: const TextStyle(
                      color: Color(0xFFB42318),
                      fontSize: 12.5,
                    ),
                  ),
                ),
            ],
          ),
        ),
      ),
      actions: [
        TextButton(
          onPressed: _busy ? null : () => Navigator.of(context).pop(false),
          child: const Text('Cancel'),
        ),
        FilledButton(
          key: const ValueKey('test-run-go'),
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
