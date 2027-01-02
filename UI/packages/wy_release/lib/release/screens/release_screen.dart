import 'dart:convert';
import 'dart:typed_data';

import 'package:crypto/crypto.dart';
import 'package:file_picker/file_picker.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:wy_schema/wy_schema.dart' hide ReleaseForm;

import 'package:wy_studio_core/providers/api_config_provider.dart';
import 'package:wy_studio_core/providers/repository_provider.dart';
import 'package:wy_network/api/api_client.dart';
import 'package:wy_network/api/wem_error_presentation.dart';
import 'package:wy_studio_core/providers/definition_provider.dart';
import 'package:wy_release/release/models/release_form.dart';
import 'package:wy_release/release/models/release_plan.dart';
import 'package:wy_release/release/services/release_signature_verifier.dart';
import 'package:wy_release/release/widgets/release_center_panel.dart';

/// Testable boundary for the platform-specific archive save dialog.
typedef ReleaseArchiveSaver = Future<String?> Function(
  String fileName,
  Uint8List bytes,
);

/// Studio-owned release workflow: preview a publisher-owned plan, then
/// generate and save the archive as a distinct operation.
class ReleaseScreen extends ConsumerStatefulWidget {
  const ReleaseScreen({super.key, this.saveArchive, this.signatureVerifier});

  /// Optional platform adapter; production uses FilePicker by default.
  final ReleaseArchiveSaver? saveArchive;

  /// Trust policy for publisher signatures; defaults to operator build config.
  final ReleaseSignatureVerifier? signatureVerifier;

  @override
  ConsumerState<ReleaseScreen> createState() => _ReleaseScreenState();
}

class _ReleaseScreenState extends ConsumerState<ReleaseScreen> {
  String? _selectedProjectId;
  ReleaseForm _form = const ReleaseForm();
  ReleasePlan? _plan;
  String? _planProjectId;
  ReleaseForm? _planForm;
  String? _planFormFingerprint;
  int _inputRevision = 0;
  WemErrorPresentation? _previewFailure;
  String? _previewError;
  String? _downloadError;
  String? _downloadSecurityNotice;
  bool _previewBusy = false;
  bool _downloading = false;

  @override
  void initState() {
    super.initState();
    _selectedProjectId = ref.read(activeProjectIdProvider);
  }

  void _changeProject(String? projectId) {
    setState(() {
      _inputRevision++;
      _selectedProjectId = projectId;
      _plan = null;
      _planProjectId = null;
      _planForm = null;
      _planFormFingerprint = null;
      _previewFailure = null;
      _previewError = null;
      _downloadError = null;
      _downloadSecurityNotice = null;
    });
  }

  void _changeForm(ReleaseForm form) {
    setState(() {
      _inputRevision++;
      _form = form;
      _plan = null;
      _planProjectId = null;
      _planForm = null;
      _planFormFingerprint = null;
      _previewFailure = null;
      _previewError = null;
      _downloadError = null;
      _downloadSecurityNotice = null;
    });
  }

  Future<void> _preview() async {
    final projectId = _selectedProjectId;
    final formSnapshot = _form;
    final formFingerprint = jsonEncode(formSnapshot.toJson());
    final revision = _inputRevision;
    if (projectId == null ||
        _previewBusy ||
        _downloading ||
        formSnapshot.problem != null)
      return;
    setState(() {
      _previewBusy = true;
      _plan = null;
      _planProjectId = null;
      _planForm = null;
      _planFormFingerprint = null;
      _previewFailure = null;
      _previewError = null;
      _downloadError = null;
      _downloadSecurityNotice = null;
    });
    try {
      final plan = await ref
          .read(repositoryProvider)
          .planRelease(projectId, formSnapshot);
      if (!mounted || revision != _inputRevision) return;
      setState(() {
        _plan = plan;
        _planProjectId = projectId;
        _planForm = formSnapshot;
        _planFormFingerprint = formFingerprint;
      });
    } on WayangApiException catch (error) {
      if (!mounted || revision != _inputRevision) return;
      setState(() {
        _previewFailure = WemErrorPresentation.fromException(error);
      });
    } catch (_) {
      if (!mounted || revision != _inputRevision) return;
      setState(() {
        _previewError = 'The release preview could not be prepared. Check the connection and try again.';
      });
    } finally {
      if (mounted) setState(() => _previewBusy = false);
    }
  }

  Future<String?> _saveArchive(String fileName, Uint8List bytes) async {
    final customSaver = widget.saveArchive;
    if (customSaver != null) return customSaver(fileName, bytes);

    final savedLocation = await FilePicker.saveFile(
      dialogTitle: 'Save generated Wayang release',
      fileName: fileName,
      bytes: bytes,
    );
    return savedLocation?.toString();
  }

  Future<void> _download() async {
    final projectId = _selectedProjectId;
    final plan = _plan;
    final plannedProjectId = _planProjectId;
    final plannedForm = _planForm;
    final currentFingerprint = jsonEncode(_form.toJson());
    if (projectId == null ||
        plan == null ||
        plannedForm == null ||
        plannedProjectId == null ||
        plannedProjectId != projectId ||
        _planFormFingerprint != currentFingerprint ||
        _downloading ||
        _previewBusy) {
      setState(() {
        _downloadError = 'The release inputs changed after preview. Preview the release again before downloading.';
      });
      return;
    }
    setState(() {
      _downloading = true;
      _downloadError = null;
      _downloadSecurityNotice = null;
    });
    try {
      final archive = await ref
          .read(repositoryProvider)
          .downloadRelease(plannedProjectId, plannedForm);
      if (!mounted) return;
      if (archive.bytes.isEmpty) {
        setState(() {
          _downloadError = 'The publisher returned an empty release archive.';
        });
        return;
      }
      // The plan's bundleSha256 identifies the exported workspace bundle, not
      // the generated ZIP. Verify the archive against the digest on the binary
      // release response instead.
      final responseDigest = archive
          .header('x-wayang-release-sha256')
          ?.trim()
          .toLowerCase();
      var digestVerified = false;
      if (responseDigest != null && responseDigest.isNotEmpty) {
        if (!RegExp(r'^[0-9a-f]{64}$').hasMatch(responseDigest)) {
          setState(() {
            _downloadError = 'The publisher returned an invalid archive SHA-256 digest. The file was not saved.';
          });
          return;
        }
        final actualDigest = sha256.convert(archive.bytes).toString();
        if (actualDigest != responseDigest) {
          setState(() {
            _downloadError = 'The generated archive failed its SHA-256 integrity check. The file was not saved; generate a new release or contact the publisher.';
          });
          return;
        }
        digestVerified = true;
      }
      final signatureVerifier =
          widget.signatureVerifier ??
          ReleaseSignatureVerifier.fromEnvironment();
      final signatureCheck = await signatureVerifier.verify(
        archiveBytes: archive.bytes,
        signatureBase64: archive.header('x-wayang-release-signature-ed25519'),
        keyId: archive.header('x-wayang-release-key-id'),
      );
      if (!mounted) return;
      switch (signatureCheck.status) {
        case ReleaseSignatureStatus.verified:
          setState(() {
            _downloadSecurityNotice =
                'Publisher signature verified with trusted key ${signatureCheck.keyId}.';
          });
          break;
        case ReleaseSignatureStatus.unsigned:
          if (signatureVerifier.requireSignature) {
            setState(() {
              _downloadError = 'The publisher did not sign this release. The file was not saved because signature verification is required.';
            });
            return;
          }
          setState(() {
            _downloadSecurityNotice = digestVerified
                ? 'This release is unsigned. Its SHA-256 digest was checked, but publisher authenticity was not verified.'
                : 'This release is unsigned and the publisher supplied no archive digest. Publisher authenticity and archive integrity were not verified.';
          });
          break;
        case ReleaseSignatureStatus.unknownKey:
          setState(() {
            _downloadError =
                'The release was signed by an untrusted publisher key (${signatureCheck.keyId}). The file was not saved. Configure this key through the operator trust settings.';
          });
          return;
        case ReleaseSignatureStatus.invalid:
          setState(() {
            _downloadError =
                'The release signature is invalid. The file was not saved.';
          });
          return;
        case ReleaseSignatureStatus.malformed:
          setState(() {
            _downloadError = 'The publisher returned incomplete or malformed signature metadata. The file was not saved.';
          });
          return;
      }
      final savedPath = await _saveArchive(plan.zipName, archive.bytes);
      if (!mounted) return;
      if (savedPath == null) return;
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text('Release archive saved: $savedPath')),
      );
    } on WayangApiException catch (error) {
      if (!mounted) return;
      setState(() {
        _downloadError = WemErrorPresentation.fromException(error)
            .displayMessage;
      });
    } catch (_) {
      if (!mounted) return;
      setState(() {
        _downloadError =
            'The release archive could not be generated or saved. Try again.';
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
        if (items.isEmpty) {
          return Center(
            child: Padding(
              padding: const EdgeInsets.all(24),
              child: ConstrainedBox(
                constraints: const BoxConstraints(maxWidth: 480),
                child: Column(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    const Icon(Icons.inventory_2_outlined, size: 40),
                    const SizedBox(height: 12),
                    Text(
                      'Create a project before preparing a release',
                      style: Theme.of(context).textTheme.titleMedium,
                      textAlign: TextAlign.center,
                    ),
                    const SizedBox(height: 8),
                    const Text(
                      'Release preparation starts from a Wayang project. Create or import a project, then return here to preview its published definitions.',
                      textAlign: TextAlign.center,
                    ),
                  ],
                ),
              ),
            ),
          );
        }
        final selected =
            items.any((project) => project.id == _selectedProjectId)
            ? _selectedProjectId
            : items.any(
                (project) => project.id == ref.read(activeProjectIdProvider),
              )
            ? ref.read(activeProjectIdProvider)
            : items.isEmpty
            ? null
            : items.first.id;
        if (selected != _selectedProjectId) {
          WidgetsBinding.instance.addPostFrameCallback((_) {
            if (mounted) _changeProject(selected);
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
            downloadSecurityNotice: _downloadSecurityNotice,
            baseUrl: baseUrl,
          ),
        );
      },
    );
  }
}
