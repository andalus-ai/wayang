part of '../dmn_screen.dart';

class _TestPanel extends ConsumerStatefulWidget {
  const _TestPanel({required this.table});
  final DmnDecisionTable table;

  @override
  ConsumerState<_TestPanel> createState() => _TestPanelState();
}

class _TestPanelState extends ConsumerState<_TestPanel> {
  final Map<String, dynamic> _inputValues = {};
  Map<String, dynamic>? _result;
  String? _error;
  bool _evaluating = false;

  /// The variable path a column reads: its expression when that is a plain (dotted) name, else its label.
  static String _path(DmnColumn col) {
    final e = col.expression.trim();
    return RegExp(r'^[A-Za-z_][A-Za-z0-9_.]*$').hasMatch(e) ? e : col.label;
  }

  /// `applicant.age` -> {applicant: {age: v}} so the server's expression scope finds it.
  Map<String, dynamic> _nested() {
    final root = <String, dynamic>{};
    _inputValues.forEach((path, v) {
      final parts = path.split('.');
      var cur = root;
      for (var i = 0; i < parts.length - 1; i++) {
        final next = cur[parts[i]];
        cur = next is Map<String, dynamic>
            ? next
            : (cur[parts[i]] = <String, dynamic>{});
      }
      cur[parts.last] = v;
    });
    return root;
  }

  Future<void> _evaluate() async {
    setState(() {
      _evaluating = true;
      _error = null;
    });
    try {
      final result = await ref
          .read(dmnEvaluationPortProvider)
          .evaluate(widget.table, _nested());
      if (!mounted) return;
      setState(() {
        _result = result;
        _evaluating = false;
      });
    } catch (e) {
      if (!mounted) return;
      setState(() {
        _result = null;
        _error = e is DmnEvaluationException ? e.message : '$e';
        _evaluating = false;
      });
    }
  }

  @override
  Widget build(BuildContext context) {
    final table = widget.table;
    return WdsSurface(
      padding: const EdgeInsets.all(18),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(
            'Test this decision',
            style: Theme.of(context).textTheme.titleMedium,
          ),
          const SizedBox(height: 4),
          Text(
            'Runs the table on the server, with the same engine that executes published processes.',
            style: Theme.of(context).textTheme.bodySmall,
          ),
          const SizedBox(height: 16),
          ...table.inputs.map(
            (col) => Padding(
              padding: const EdgeInsets.symmetric(vertical: 6),
              child: _buildInputField(col),
            ),
          ),
          const SizedBox(height: 12),
          SizedBox(
            width: double.infinity,
            child: ElevatedButton.icon(
              onPressed: _evaluating ? null : _evaluate,
              icon: _evaluating
                  ? const SizedBox(
                      width: 14,
                      height: 14,
                      child: CircularProgressIndicator(
                        strokeWidth: 2,
                        color: Colors.white,
                      ),
                    )
                  : const Icon(Icons.play_arrow_rounded, size: 16),
              label: const Text('Evaluate'),
            ),
          ),
          if (_error != null) ...[
            const SizedBox(height: 12),
            Text(
              _error!,
              style: const TextStyle(fontSize: 11.5, color: AppColors.danger),
            ),
          ],
          if (_result != null) ...[
            const SizedBox(height: 16),
            const Divider(height: 1),
            const SizedBox(height: 14),
            const WdsSectionHeader(title: 'Output'),
            if (_result!.isEmpty)
              const WdsBadge(
                label: 'No result',
                tone: WdsBadgeTone.neutral,
                dense: true,
              ),
            ..._result!.entries.map(
              (e) => WdsPropertyRow(
                label: e.key,
                value: Text(
                  '${e.value}',
                  style: Theme.of(context).textTheme.bodyMedium
                      ?.copyWith(fontFamily: 'monospace', fontSize: 12.5),
                ),
                valueAlignment: CrossAxisAlignment.start,
              ),
            ),
          ],
        ],
      ),
    );
  }

  Widget _buildInputField(DmnColumn col) {
    if (col.type == DmnType.boolean) {
      final current = _inputValues[_path(col)] as bool? ?? false;
      return Material(
        color: Colors.transparent,
        child: SwitchListTile(
          dense: true,
          contentPadding: EdgeInsets.zero,
          title: Text(col.label, style: const TextStyle(fontSize: 12.5)),
          value: current,
          onChanged: (v) => setState(() => _inputValues[_path(col)] = v),
        ),
      );
    }
    return TextFormField(
      decoration: InputDecoration(
        isDense: true,
        labelText: col.label,
        helperText: _path(col) == col.label ? null : _path(col),
      ),
      keyboardType: col.type == DmnType.number
          ? TextInputType.number
          : TextInputType.text,
      style: const TextStyle(fontSize: 13),
      onChanged: (v) {
        if (col.type == DmnType.number) {
          _inputValues[_path(col)] = num.tryParse(v) ?? v;
        } else {
          _inputValues[_path(col)] = v;
        }
      },
    );
  }
}

