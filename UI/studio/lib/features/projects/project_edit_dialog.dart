import 'package:material_ui/material_ui.dart';
import 'package:wy_network/api/api_client.dart';
import 'package:wy_network/api/wem_error_presentation.dart';

import 'project_edit.dart';

/// Dialog for creating or renaming a project.
///
/// Persistence remains injected through [onSave], so this presentation
/// component can be tested without depending on the Studio repository.
class ProjectEditDialog extends StatefulWidget {
  const ProjectEditDialog({
    super.key,
    required this.id,
    required this.current,
    required this.others,
    required this.onSave,
  });

  final String? id;
  final String? current;
  final List<String> others;
  final Future<void> Function(String name) onSave;

  @override
  State<ProjectEditDialog> createState() => _ProjectEditDialogState();
}

class _ProjectEditDialogState extends State<ProjectEditDialog> {
  late final TextEditingController _controller;
  String? _error;
  bool _busy = false;

  @override
  void initState() {
    super.initState();
    _controller = TextEditingController(text: widget.current ?? '');
  }

  @override
  void dispose() {
    _controller.dispose();
    super.dispose();
  }

  Future<void> _submit() async {
    if (_busy) return;
    final problem = projectNameProblem(_controller.text, widget.others);
    if (problem != null) {
      setState(() => _error = problem);
      return;
    }

    final name = _controller.text.trim();
    if (widget.id != null && name == widget.current) {
      Navigator.pop(context, false);
      return;
    }

    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await widget.onSave(name);
      if (mounted) Navigator.pop(context, true);
    } catch (exception) {
      if (mounted) {
        final presentation = exception is WayangApiException
            ? WemErrorPresentation.fromException(exception)
            : null;
        const nameAliases = ['name', '/name', 'project.name'];
        final unmatched =
            presentation?.unmatchedFieldMessages(nameAliases) ?? const [];
        final fieldMessage = presentation?.messageForField(nameAliases);
        setState(() {
          _busy = false;
          // Unmatched fields remain visible instead of disappearing when the
          // project name also has a recognized server-side validation error.
          _error = fieldMessage ??
              (unmatched.isNotEmpty
                  ? unmatched.join('\n')
                  : (presentation?.displayMessage ?? errText(exception)));
        });
      }
    }
  }

  @override
  Widget build(BuildContext context) {
    return AlertDialog(
      title: Text(widget.id == null ? 'New project' : 'Rename project'),
      content: TextField(
        controller: _controller,
        autofocus: true,
        maxLength: kMaxProjectName,
        enabled: !_busy,
        onSubmitted: (_) => _submit(),
        decoration: InputDecoration(labelText: 'Name', errorText: _error),
      ),
      actions: [
        TextButton(
          onPressed: _busy ? null : () => Navigator.pop(context, false),
          child: const Text('Cancel'),
        ),
        ElevatedButton(
          onPressed: _busy ? null : _submit,
          child: _busy
              ? const SizedBox(
                  width: 16,
                  height: 16,
                  child: CircularProgressIndicator(strokeWidth: 2))
              : const Text('Save'),
        ),
      ],
    );
  }
}
