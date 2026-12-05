import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../wds_bpmn/core/theme.dart';
import '../../wds_bpmn/data/api_client.dart' show errText;
import '../../wds_bpmn/data/test_run.dart';
import '../../wds_bpmn/providers/app_providers.dart';
import 'widgets/debug_panel.dart';

/// Asks for the input and mocks of a test run, runs it on the server and opens the result in the debug dock. Returns whether a run
/// was shown.
Future<bool> showTestRunDialog(
  BuildContext context, {
  required String processId,
}) async {
  final ok = await showDialog<bool>(
    context: context,
    builder: (_) => _TestRunDialog(processId: processId),
  );
  return ok == true;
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

  Future<void> _run() async {
    final input = parseJsonObject(_input.text);
    final connectors = parseJsonObject(_connectors.text);
    final waits = parseJsonObject(_waits.text);
    setState(() {
      _inputError = input.error;
      _connectorsError = connectors.error;
      _waitsError = waits.error;
      _failure = null;
    });
    if (input.error != null || connectors.error != null || waits.error != null)
      return;
    setState(() => _busy = true);
    try {
      final result = await ref
          .read(repositoryProvider)
          .testRun(
            testRunBody(
              processId: widget.processId,
              input: input.value!,
              connectors: connectors.value!,
              waits: waits.value!,
            ),
          );
      ref.read(bpmnTestRunProvider.notifier).state = result;
      ref.read(bpmnDebugOpenProvider.notifier).state = true;
      if (mounted) Navigator.of(context).pop(true);
    } catch (e) {
      if (mounted) {
        setState(() {
          _busy = false;
          _failure = errText(e);
        });
      }
    }
  }

  Widget _field(
    String key,
    String label,
    String hint,
    TextEditingController c,
    String? error, {
    int lines = 3,
  }) => Padding(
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
                'Runs the saved draft with every connector and agent replaced by a mock: nothing is sent, stored or charged, and no secret is '
                'read. Unsaved changes are saved first. It checks routing, conditions and mappings, not that a real connector or credential works.',
                style: TextStyle(fontSize: 12.5),
              ),
              _field(
                'test-run-input',
                'Input (JSON object)',
                '{"amount": 1200}',
                _input,
                _inputError,
              ),
              _field(
                'test-run-connectors',
                'Connector responses (optional)',
                '{"slack": {"ok": true}}',
                _connectors,
                _connectorsError,
                lines: 2,
              ),
              _field(
                'test-run-waits',
                'Outputs for human tasks and waits, by node id (optional)',
                '{"approve": {"approved": true}}',
                _waits,
                _waitsError,
                lines: 2,
              ),
              if (_failure != null)
                Padding(
                  padding: const EdgeInsets.only(top: 10),
                  child: Text(
                    _failure!,
                    style: const TextStyle(
                      color: AppColors.danger,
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
