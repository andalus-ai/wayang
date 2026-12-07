import 'package:flutter/foundation.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import 'package:wy_core/wy_core.dart';
import 'package:wds/wds.dart';
import 'feedback_model.dart';
import 'feedback_host.dart';

/// Opens the feedback form. [error] pre-fills an error report with what the app caught (the person can edit or remove it before sending);
/// [details] adds short named details such as a run id. Nothing leaves the app until the person presses Send, and the form shows exactly
/// what will be sent.
Future<void> showFeedbackDialog(
  BuildContext context, {
  FeedbackKind kind = FeedbackKind.comment,
  FeedbackCapturedError? error,
  Map<String, String> details = const {},
  String? message,
}) => showDialog<void>(
  context: context,
  barrierDismissible: false,
  builder: (_) => FeedbackDialog(
    kind: kind,
    error: error,
    extra: details,
    message: message,
  ),
);

class FeedbackDialog extends ConsumerStatefulWidget {
  const FeedbackDialog({
    super.key,
    required this.kind,
    this.error,
    this.extra = const {},
    this.message,
  });

  final FeedbackKind kind;
  final FeedbackCapturedError? error;
  final Map<String, String> extra;
  final String? message;

  @override
  ConsumerState<FeedbackDialog> createState() => _FeedbackDialogState();
}

class _FeedbackDialogState extends ConsumerState<FeedbackDialog> {
  late FeedbackKind _kind = widget.error != null
      ? FeedbackKind.error
      : widget.kind;
  late final TextEditingController _message = TextEditingController(
    text: widget.message ?? widget.error?.message ?? '',
  );
  late bool _withStack = widget.error != null && widget.error!.stack.isNotEmpty;
  String? _rating;
  bool _busy = false;
  String? _problem;

  @override
  void initState() {
    super.initState();
    _message.addListener(() => setState(() {}));
  }

  @override
  void dispose() {
    _message.dispose();
    super.dispose();
  }

  Map<String, dynamic> _request() => feedbackRequest(
    kind: _kind,
    rating: _rating,
    message: _message.text,
    context: {
      'screen': ref.read(feedbackHostProvider).activeSection ?? '',
      'platform': defaultTargetPlatform.name,
      ...widget.extra,
      if (_withStack && widget.error != null) 'stack': widget.error!.stack,
    },
  );

  /// Cancel keeps what the person typed from vanishing by accident: confirm when the text was changed.
  Future<void> _cancel() async {
    final initial = widget.message ?? widget.error?.message ?? '';
    if (_message.text.trim() != initial.trim()) {
      final ok = await showDialog<bool>(
        context: context,
        builder: (dialogContext) => AlertDialog(
          title: const Text('Discard this feedback?'),
          content: const Text('What you wrote will be lost.'),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(dialogContext, false),
              child: const Text('Keep editing'),
            ),
            FilledButton(
              onPressed: () => Navigator.pop(dialogContext, true),
              child: const Text('Discard'),
            ),
          ],
        ),
      ) ?? false;
      if (!ok || !mounted) return;
    }
    Navigator.pop(context);
  }

  Future<void> _send() async {
    final problem = feedbackProblem(
      _kind,
      rating: _rating,
      message: _message.text,
    );
    if (problem != null) {
      setState(() => _problem = problem);
      return;
    }
    setState(() {
      _busy = true;
      _problem = null;
    });
    try {
      await ref.read(feedbackHostProvider).sendFeedback(_request());
      if (!mounted) return;
      if (widget.error != null)
        ref.read(feedbackHostProvider).clearCapturedError();
      Navigator.pop(context);
      showToast(context, 'Thank you: feedback sent');
    } catch (e) {
      if (!mounted) return;
      setState(() {
        _busy = false;
        _problem = '$e';
      });
    }
  }

  @override
  Widget build(BuildContext context) {
    return AlertDialog(
      title: const Text('Send feedback'),
      content: SizedBox(
        width: 460,
        child: SingleChildScrollView(
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Wrap(
                spacing: 8,
                children: [
                  for (final k in FeedbackKind.values)
                    ChoiceChip(
                      label: Text(k.label),
                      selected: _kind == k,
                      onSelected: _busy
                          ? null
                          : (_) => setState(() => _kind = k),
                    ),
                ],
              ),
              if (_kind == FeedbackKind.rating) ...[
                const SizedBox(height: 10),
                Row(
                  children: [
                    for (final r in const ['up', 'down'])
                      IconButton(
                        tooltip: r == 'up' ? 'Helpful' : 'Not helpful',
                        icon: Icon(
                          r == 'up'
                              ? Icons.thumb_up_alt_rounded
                              : Icons.thumb_down_alt_rounded,
                          color: _rating == r ? AppColors.primaryBright : null,
                        ),
                        onPressed: _busy
                            ? null
                            : () => setState(() => _rating = r),
                      ),
                  ],
                ),
              ],
              const SizedBox(height: 10),
              TextField(
                controller: _message,
                minLines: 3,
                maxLines: 8,
                maxLength: feedbackMaxMessage,
                enabled: !_busy,
                decoration: InputDecoration(
                  labelText: _kind == FeedbackKind.error
                      ? 'What happened?'
                      : _kind == FeedbackKind.rating
                      ? 'Anything to add? (optional)'
                      : 'Your feedback',
                  helperText: 'Do not paste passwords or keys. Anything that looks like one is masked, but check first.',
                  helperMaxLines: 2,
                ),
              ),
              if (widget.error != null && widget.error!.stack.isNotEmpty)
                SwitchListTile(
                  dense: true,
                  contentPadding: EdgeInsets.zero,
                  title: const Text(
                    'Include the technical details (stack trace)',
                    style: TextStyle(fontSize: 12.5),
                  ),
                  value: _withStack,
                  onChanged: _busy
                      ? null
                      : (v) => setState(() => _withStack = v),
                ),
              ExpansionTile(
                tilePadding: EdgeInsets.zero,
                title: const Text(
                  'What will be sent',
                  style: TextStyle(fontSize: 12.5),
                ),
                children: [
                  Align(
                    alignment: Alignment.centerLeft,
                    child: SelectableText(
                      feedbackPreview(_request()),
                      style: const TextStyle(
                        fontSize: 11,
                        fontFamily: 'monospace',
                      ),
                    ),
                  ),
                ],
              ),
              if (_problem != null)
                Text(_problem!, style: TextStyle(color: Theme.of(context).colorScheme.error)),
            ],
          ),
        ),
      ),
      actions: [
        WdsButton(
          label: 'Cancel',
          variant: WdsButtonVariant.tertiary,
          onPressed: _busy ? null : _cancel,
        ),
        WdsButton(
          label: _busy ? 'Sending...' : 'Send',
          onPressed: _busy ? null : _send,
          isLoading: _busy,
        ),
      ],
    );
  }
}
