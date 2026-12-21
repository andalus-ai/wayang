import 'package:file_picker/file_picker.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:wy_schema/wy_schema.dart';

import '../../../providers/api_config_provider.dart';
import '../../../providers/repository_provider.dart';
import '../../api/api_client.dart';
import '../../api/wem_error_presentation.dart';
import '../../projects/provider/project_provider.dart';
import '../models/release_form.dart';
import '../models/release_plan.dart';
import '../widgets/release_center_panel.dart';

/// Studio-owned release workflow: preview a publisher-owned plan, then
/// generate and save the archive as a distinct operation.
class ReleaseScreen extends ConsumerStatefulWidget {
  const ReleaseScreen({super.key});

  @override
  ConsumerState<ReleaseScreen> createState() => _ReleaseScreenState();
}

class _ReleaseScreenState extends ConsumerState<ReleaseScreen> {
  String? _selectedProjectId;
  ReleaseForm _form = const ReleaseForm();
  ReleasePlan? _plan;
  WemErrorPresentation? _previewFailure;
  String? _previewError;
  String? _downloadError;
  bool _previewBusy = false;
  bool _downloading = false;

  @override
  void initState() {
    super.initState();
    _selectedProjectId = ref.read(activeProjectIdProvider);
  }

  void _changeProject(String? projectId) {
    setState(() {
      _selectedProjectId = projectId;
      _plan = null;
      _previewFailure = null;
      _previewError = null;
      _downloadError = null;
    });
  }

  void _changeForm(ReleaseForm form) {
    setState(() {
      _form = form;
      _plan = null;
      _previewFailure = null;
      _previewError = null;
      _downloadError = null;
    });
  }

  Future<void> _preview() async {
    final projectId = _selectedProjectId;
    if (projectId == null || _previewBusy || _downloading || _form.problem != null) return;
    setState(() {
      _previewBusy = true;
      _plan = null;
      _previewFailure = null;
      _previewError = null;
      _downloadError = null;
    });
    try {
      final plan = await ref.read(repositoryProvider).planRelease(projectId, _form);
      if (!mounted) return;
      setState(() => _plan = plan);
    } on WayangApiException catch (error) {
      if (!mounted) return;
      setState(() {
        _previewFailure = WemErrorPresentation.fromException(error);
      });
    } catch (_) {
      if (!mounted) return;
      setState(() {
        _previewError = 'The release preview could not be prepared. Check the connection and try again.';
      });
    } finally {
      if (mounted) setState(() => _previewBusy = false);
    }
  }

  Future<void> _download() async {
    final projectId = _selectedProjectId;
    final plan = _plan;
    if (projectId == null || plan == null || _downloading || _previewBusy) return;
    setState(() {
      _downloading = true;
      _downloadError = null;
    });
    try {
      final archive = await ref
          .read(repositoryProvider)
          .downloadRelease(projectId, _form);
      if (!mounted) return;
      if (archive.bytes.isEmpty) {
        setState(() {
          _downloadError = 'The publisher returned an empty release archive.';
        });
        return;
      }
      final savedPath = await FilePicker.platform.saveFile(
        dialogTitle: 'Save generated Wayang release',
        fileName: plan.zipName,
        bytes: archive.bytes,
      );
      if (!mounted) return;
      if (savedPath == null) return;
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text('Release archive saved: $savedPath')),
      );
    } on WayangApiException catch (error) {
      if (!mounted) return;
      setState(() {
        _downloadError = WemErrorPresentation.fromException(error).displayMessage;
      });
    } catch (_) {
      if (!mounted) return;
      setState(() {
        _downloadError = 'The release archive could not be generated or saved. Try again.';
      });
    } finally {
      if (mounted) setState(() => _downloading = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final projects = ref.watch(projectsProvider);
    final baseUrl = ref.watch(apiConfigProvider).baseUrl;
    return projects.when(
      loading: () => const Center(child: CircularProgressIndicator()),
      error: (_, __) => Center(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            const Text('Projects could not be loaded for release preparation.'),
            const SizedBox(height: 8),
            OutlinedButton(
              onPressed: () => ref.invalidate(projectsProvider),
              child: const Text('Retry'),
            ),
          ],
        ),
      ),
      data: (items) {
        final selected = items.any((project) => project.id == _selectedProjectId)
            ? _selectedProjectId
            : items.any((project) =>
                    project.id == ref.read(activeProjectIdProvider))
                ? ref.read(activeProjectIdProvider)
                : items.isEmpty
                    ? null
                    : items.first.id;
        if (selected != _selectedProjectId) {
          WidgetsBinding.instance.addPostFrameCallback((_) {
            if (mounted) setState(() => _selectedProjectId = selected);
          });
        }
        return SingleChildScrollView(
          padding: const EdgeInsets.all(20),
          child: ReleaseCenterPanel(
            projectItems: [
              for (final Project project in items)
                DropdownMenuItem<String>(
                  value: project.id,
                  child: Text(project.name, overflow: TextOverflow.ellipsis),
                ),
            ],
            selectedProjectId: selected,
            onProjectChanged: _changeProject,
            form: _form,
            onFormChanged: _changeForm,
            onPlan: _preview,
            onDownload: _download,
            downloading: _downloading,
            busy: _previewBusy || _downloading,
            plan: _plan,
            error: _previewError,
            failure: _previewFailure,
            downloadError: _downloadError,
            baseUrl: baseUrl,
          ),
        );
      },
    );
  }
}
