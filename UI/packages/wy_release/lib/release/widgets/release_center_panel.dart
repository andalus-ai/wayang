import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';
import 'package:wds/wds.dart';

import 'package:wy_network/api/wem_error_presentation.dart';
import 'package:wy_release/release/models/release_form.dart';
import 'package:wy_release/release/models/release_plan.dart';
import 'agent_delegation_compatibility_card.dart';
import '../services/release_helper.dart';

/// A focused release workspace. It presents the server's release plan as the
/// source of truth and never attempts to reproduce dependency resolution in
/// Studio.
class ReleaseCenterPanel extends StatelessWidget {
  const ReleaseCenterPanel({
    super.key,
    required this.projectItems,
    required this.selectedProjectId,
    required this.onProjectChanged,
    required this.form,
    required this.onFormChanged,
    required this.onPlan,
    required this.onDownload,
    required this.downloading,
    required this.busy,
    required this.plan,
    required this.error,
    this.failure,
    this.downloadError,
    this.downloadSecurityNotice,
    required this.baseUrl,
  });

  final List<DropdownMenuItem<String>> projectItems;
  final String? selectedProjectId;
  final ValueChanged<String?> onProjectChanged;
  final ReleaseForm form;
  final ValueChanged<ReleaseForm> onFormChanged;
  final VoidCallback onPlan;
  final Future<void> Function() onDownload;
  final bool downloading;
  final bool busy;
  final ReleasePlan? plan;
  /// Structured failure from the release-plan preview request, when available.
  /// This is deliberately separate from deployment errors and does not imply
  /// that a deployment operation has run.
  final WemErrorPresentation? failure;
  final String? error;
  /// Archive generation/save failure; deliberately separate from preview errors.
  final String? downloadError;
  /// Integrity/signature status for the last generated archive.
  final String? downloadSecurityNotice;
  final String baseUrl;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final problem = form.problem;
    return WdsSurface(
      padding: EdgeInsets.zero,
      child: Padding(
        padding: const EdgeInsets.all(20),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                DecoratedBox(
                  decoration: BoxDecoration(
                    color: colors.primaryContainer,
                    borderRadius: BorderRadius.circular(12),
                  ),
                  child: Padding(
                    padding: const EdgeInsets.all(11),
                    child: Icon(Icons.rocket_launch_outlined,
                        color: colors.onPrimaryContainer),
                  ),
                ),
                const SizedBox(width: 14),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text('Release project',
                          style: theme.textTheme.titleLarge
                              ?.copyWith(fontWeight: FontWeight.w700)),
                      const SizedBox(height: 4),
                      Text(
                        'Prepare a portable application from published definitions. The generated project runs independently of Wayang Studio.',
                        style: theme.textTheme.bodyMedium
                            ?.copyWith(color: colors.onSurfaceVariant),
                      ),
                    ],
                  ),
                ),
              ],
            ),
            const SizedBox(height: 20),
            _stepHeader(context, '01', 'Choose project and target'),
            const SizedBox(height: 10),
            LayoutBuilder(
              builder: (context, constraints) {
                final wide = constraints.maxWidth >= 620;
                final width = wide
                    ? (constraints.maxWidth - 12) / 2
                    : constraints.maxWidth;
                return Wrap(
                  spacing: 12,
                  runSpacing: 12,
                  children: [
                    SizedBox(
                      width: width,
                      child: DropdownButtonFormField<String>(
                        initialValue: selectedProjectId,
                        isExpanded: true,
                        decoration: const InputDecoration(
                          labelText: 'Project',
                          helperText: 'Only published definition versions ship.',
                        ),
                        items: projectItems,
                        onChanged: busy ? null : onProjectChanged,
                      ),
                    ),
                    SizedBox(
                      width: width,
                      child: DropdownButtonFormField<String>(
                        initialValue: form.target,
                        isExpanded: true,
                        decoration: const InputDecoration(
                          labelText: 'Runtime target',
                          helperText: 'Choose where the generated application runs.',
                        ),
                        items: const [
                          DropdownMenuItem(
                              value: 'STANDALONE',
                              child: Text('Standalone application')),
                          DropdownMenuItem(
                              value: 'SERVICE', child: Text('HTTP service')),
                          DropdownMenuItem(
                              value: 'GAMELAN',
                              child: Text('Durable service · Gamelan')),
                        ],
                        onChanged: busy
                            ? null
                            : (value) => _change(
                                form.copyWith(target: value), onFormChanged),
                      ),
                    ),
                  ],
                );
              },
            ),
            const SizedBox(height: 18),
            _stepHeader(context, '02', 'Configure the application'),
            const SizedBox(height: 10),
            DropdownButtonFormField<String>(
              initialValue: form.profile,
              decoration: const InputDecoration(
                labelText: 'Runtime profile',
                helperText:
                    'Controls the capability families available to the generated runtime.',
              ),
              items: [
                for (final profile in ReleaseForm.profiles)
                  DropdownMenuItem(
                    value: profile,
                    child: Text(profile[0].toUpperCase() + profile.substring(1)),
                  ),
              ],
              onChanged: busy
                  ? null
                  : (value) => _change(
                      form.copyWith(profile: value), onFormChanged),
            ),
            const SizedBox(height: 12),
            LayoutBuilder(
              builder: (context, constraints) {
                final count = constraints.maxWidth >= 900
                    ? 3
                    : constraints.maxWidth >= 560
                        ? 2
                        : 1;
                const gap = 12.0;
                final width =
                    (constraints.maxWidth - gap * (count - 1)) / count;
                return Wrap(
                  spacing: gap,
                  runSpacing: 12,
                  children: [
                    _textField(context, width, 'Maven group ID', form.groupId,
                        'com.example',
                        (value) => _change(
                            form.copyWith(groupId: value), onFormChanged)),
                    _textField(
                        context,
                        width,
                        'Artifact ID',
                        form.artifactId,
                        'Derived from project name when empty',
                        (value) => _change(
                            form.copyWith(artifactId: value), onFormChanged)),
                    _textField(context, width, 'Version', form.version,
                        '1.0.0',
                        (value) => _change(
                            form.copyWith(version: value), onFormChanged)),
                    _textField(
                        context,
                        width,
                        'Java package',
                        form.packageName,
                        'Derived when empty',
                        (value) => _change(
                            form.copyWith(packageName: value), onFormChanged)),
                    if (form.target != 'STANDALONE')
                      _textField(context, width, 'HTTP port', '${form.port}',
                          '8080', (value) {
                        final port = int.tryParse(value) ?? 0;
                        _change(form.copyWith(port: port), onFormChanged);
                      }),
                  ],
                );
              },
            ),
            if (problem != null) ...[
              const SizedBox(height: 10),
              _inlineMessage(context, problem, Icons.error_outline,
                  colors.error),
            ],
            const SizedBox(height: 18),
            Row(
              children: [
                Expanded(
                  child: Text(
                    'The preview is generated by the publisher using the selected project’s published versions.',
                    style: theme.textTheme.bodySmall
                        ?.copyWith(color: colors.onSurfaceVariant),
                  ),
                ),
                const SizedBox(width: 12),
                WdsButton(
                  label: busy && !downloading ? 'Preparing…' : 'Preview release',
                  icon: Icons.fact_check_outlined,
                  isLoading: busy && !downloading,
                  onPressed: busy ||
                          selectedProjectId == null ||
                          problem != null
                      ? null
                      : onPlan,
                ),
              ],
            ),
            if (error != null || failure != null) ...[
              const SizedBox(height: 12),
              _previewFailure(context),
            ],
            if (plan != null) ...[
              const SizedBox(height: 22),
              const Divider(),
              const SizedBox(height: 14),
              _planReview(context, plan!),
              const SizedBox(height: 18),
              _downloadInstructions(context, plan!),
            ],
          ],
        ),
      ),
    );
  }

  static void _change(
      ReleaseForm value, ValueChanged<ReleaseForm> onChanged) {
    onChanged(value);
  }

  Widget _stepHeader(BuildContext context, String number, String title) {
    final colors = Theme.of(context).colorScheme;
    return Row(
      children: [
        Container(
          width: 28,
          height: 28,
          alignment: Alignment.center,
          decoration: BoxDecoration(
            color: colors.secondaryContainer,
            borderRadius: BorderRadius.circular(8),
          ),
          child: Text(number,
              style: TextStyle(
                  color: colors.onSecondaryContainer,
                  fontSize: 11,
                  fontWeight: FontWeight.w700)),
        ),
        const SizedBox(width: 10),
        Text(title,
            style: Theme.of(context)
                .textTheme
                .titleSmall
                ?.copyWith(fontWeight: FontWeight.w700)),
      ],
    );
  }

  Widget _textField(BuildContext context, double width, String label,
      String value, String hint, ValueChanged<String> onChanged) {
    return SizedBox(
      width: width,
      child: TextFormField(
        initialValue: value,
        enabled: !busy,
        decoration: InputDecoration(
          labelText: label,
          hintText: hint,
          isDense: true,
        ),
        onChanged: onChanged,
      ),
    );
  }

  Widget _planReview(BuildContext context, ReleasePlan plan) {
    final colors = Theme.of(context).colorScheme;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Row(
          children: [
            Icon(Icons.verified_outlined, color: colors.primary),
            const SizedBox(width: 8),
            Expanded(
              child: Text('Release plan is ready',
                  style: Theme.of(context)
                      .textTheme
                      .titleMedium
                      ?.copyWith(fontWeight: FontWeight.w700)),
            ),
            Chip(
              avatar: const Icon(Icons.visibility_outlined, size: 15),
              label: const Text('Preview only'),
              visualDensity: VisualDensity.compact,
            ),
          ],
        ),
        const SizedBox(height: 8),
        Text(plan.summary),
        const SizedBox(height: 12),
        Wrap(
          spacing: 8,
          runSpacing: 8,
          children: [
            _metric(context, 'Target', plan.target),
            _metric(context, 'Artifact', plan.artifactId),
            _metric(context, 'Version', plan.version),
            _metric(context, 'Definitions', '${plan.processes.length}'),
            _metric(context, 'Components', '${plan.components.length}'),
            _metric(context, 'Connectors', '${plan.connectors.length}'),
          ],
        ),
        AgentDelegationCompatibilityCard(plan: plan),
        const SizedBox(height: 12),
        if (plan.components.isNotEmpty)
          _detailList(context, 'Resolved runtime components', plan.components),
        if (plan.connectors.isNotEmpty)
          _detailList(context, 'Connectors included', plan.connectors),
        if (plan.requiredSecrets.isNotEmpty)
          _detailList(context, 'Secrets to configure at runtime',
              plan.requiredSecrets,
              note: 'Provide as WAYANG_SECRET_<NAME>. Secret values are never packaged.'),
        if (plan.requiredConfig.isNotEmpty)
          _detailList(context, 'Runtime settings', plan.requiredConfig,
              note: 'Provide as WAYANG_CONFIG_<NAME>.'),
        if (plan.notes.isNotEmpty)
          _detailList(context, 'Important deployment notes', plan.notes),
        ExpansionTile(
          tilePadding: EdgeInsets.zero,
          childrenPadding: const EdgeInsets.only(bottom: 8),
          title: const Text('Inspect dependency and provenance details'),
          subtitle: Text(
              '${plan.graphDefinitions.length} definitions · ${plan.definitionReferences.length} links · ${plan.externalReferences.length} external references · ${plan.componentEdges.length} component edges'),
          children: [
            _detailList(context, 'Published definitions and component roots', [
              for (final value in plan.graphDefinitions)
                _definitionLabel(value),
            ]),
            _detailList(context, 'Definition references', [
              for (final value in plan.definitionReferences)
                _referenceLabel(value),
            ]),
            _detailList(context, 'External capabilities and infrastructure', [
              for (final value in plan.externalReferences)
                _referenceLabel(value),
            ]),
            _detailList(context, 'Component dependency edges', [
              for (final value in plan.componentEdges)
                _componentEdgeLabel(value),
            ]),
            if (plan.files.isNotEmpty)
              _detailList(context, 'Files in the generated project', plan.files),
          ],
        ),
        if (plan.bundleSha256.isNotEmpty) ...[
          const SizedBox(height: 8),
          Text('Published bundle SHA-256',
              style: Theme.of(context).textTheme.labelMedium),
          SelectableText(plan.bundleSha256,
              style: Theme.of(context).textTheme.bodySmall?.copyWith(
                    fontFamily: 'monospace',
                  )),
        ],
      ],
    );
  }

  Widget _downloadInstructions(BuildContext context, ReleasePlan plan) {
    final projectId = selectedProjectId;
    final command = projectId == null
        ? null
        : releaseDownloadCommand(baseUrl, projectId, form, plan.zipName);
    final colors = Theme.of(context).colorScheme;
    return DecoratedBox(
      decoration: BoxDecoration(
        color: colors.surfaceContainerHighest.withValues(alpha: 0.45),
        borderRadius: BorderRadius.circular(12),
        border: Border.all(color: colors.outlineVariant),
      ),
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text('Download your release',
                style: Theme.of(context)
                    .textTheme
                    .titleSmall
                    ?.copyWith(fontWeight: FontWeight.w700)),
            const SizedBox(height: 4),
            const Text(
              'The preview is ready. Download the generated ZIP directly, or use the command for an automated build pipeline. Downloading does not deploy or activate the application.',
            ),
            const SizedBox(height: 12),
            WdsButton(
              label: downloading ? 'Generating archive…' : 'Download release ZIP',
              icon: Icons.download_outlined,
              isLoading: downloading,
              onPressed: busy || downloading ? null : onDownload,
            ),
            if (downloadError != null) ...[
              const SizedBox(height: 10),
              _inlineMessage(context, downloadError!, Icons.error_outline,
                  colors.error),
            ],
            if (downloadSecurityNotice != null) ...[
              const SizedBox(height: 10),
              _inlineMessage(context, downloadSecurityNotice!,
                  Icons.verified_user_outlined, colors.secondary),
            ],
            if (command != null) ...[
              const SizedBox(height: 12),
              Text('Automated download',
                  style: Theme.of(context).textTheme.labelLarge?.copyWith(
                        fontWeight: FontWeight.w700,
                      )),
              const SizedBox(height: 6),
              SelectableText(command,
                  style: Theme.of(context).textTheme.bodySmall?.copyWith(
                        fontFamily: 'monospace',
                      )),
              const SizedBox(height: 10),
              Align(
                alignment: Alignment.centerRight,
                child: WdsButton(
                  label: 'Copy download command',
                  icon: Icons.copy_outlined,
                  variant: WdsButtonVariant.secondary,
                  onPressed: () async {
                    await Clipboard.setData(ClipboardData(text: command));
                    if (context.mounted) {
                      ScaffoldMessenger.of(context).showSnackBar(
                        const SnackBar(
                          content: Text(
                              'Command copied. No API token is included in it.'),
                        ),
                      );
                    }
                  },
                ),
              ),
            ],
          ],
        ),
      ),
    );
  }

  Widget _metric(BuildContext context, String label, String value) {
    final colors = Theme.of(context).colorScheme;
    return Container(
      constraints: const BoxConstraints(minWidth: 110),
      padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 9),
      decoration: BoxDecoration(
        color: colors.surfaceContainerHighest.withValues(alpha: 0.45),
        borderRadius: BorderRadius.circular(9),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(label,
              style: Theme.of(context)
                  .textTheme
                  .labelSmall
                  ?.copyWith(color: colors.onSurfaceVariant)),
          const SizedBox(height: 3),
          Text(value,
              style: Theme.of(context)
                  .textTheme
                  .labelLarge
                  ?.copyWith(fontWeight: FontWeight.w700)),
        ],
      ),
    );
  }

  Widget _detailList(BuildContext context, String title, List<String> values,
      {String? note}) {
    if (values.isEmpty) return const SizedBox.shrink();
    return Padding(
      padding: const EdgeInsets.only(top: 10),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(title,
              style: Theme.of(context)
                  .textTheme
                  .labelLarge
                  ?.copyWith(fontWeight: FontWeight.w700)),
          if (note != null) ...[
            const SizedBox(height: 3),
            Text(note, style: Theme.of(context).textTheme.bodySmall),
          ],
          const SizedBox(height: 4),
          for (final value in values)
            Padding(
              padding: const EdgeInsets.symmetric(vertical: 2),
              child: Row(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  const Text('•  '),
                  Expanded(child: SelectableText(value)),
                ],
              ),
            ),
        ],
      ),
    );
  }

  /// Keeps plan-generation failures visibly separate from deployment status.
  /// Retryability is informational only; this panel does not initiate retries.
  Widget _previewFailure(BuildContext context) {
    final structured = failure;
    if (structured == null) {
      return _inlineMessage(
          context, error ?? 'Release preview could not be generated.',
          Icons.error_outline, Theme.of(context).colorScheme.error);
    }

    final colors = Theme.of(context).colorScheme;
    return Container(
      width: double.infinity,
      padding: const EdgeInsets.all(14),
      decoration: BoxDecoration(
        color: colors.errorContainer.withValues(alpha: 0.35),
        borderRadius: BorderRadius.circular(10),
        border: Border.all(color: colors.error.withValues(alpha: 0.35)),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              Icon(Icons.error_outline, size: 18, color: colors.error),
              const SizedBox(width: 8),
              Expanded(
                child: Text('Release preview failed',
                    style: TextStyle(
                        color: colors.error, fontWeight: FontWeight.w700)),
              ),
              if (structured.severity != null)
                Text(structured.severity!.toUpperCase(),
                    style: Theme.of(context).textTheme.labelSmall),
            ],
          ),
          const SizedBox(height: 6),
          SelectableText(structured.displayMessage),
          for (final field in structured.fieldErrors)
            Padding(
              padding: const EdgeInsets.only(top: 5),
              child: Text('${field.field}: ${field.message}',
                  style: Theme.of(context).textTheme.bodySmall),
            ),
          if (structured.retryable != null) ...[
            const SizedBox(height: 6),
            Text(
              structured.retryable!
                  ? 'The server marks this operation as retryable.'
                  : 'The server marks this operation as non-retryable.',
              style: Theme.of(context).textTheme.bodySmall,
            ),
          ],
        ],
      ),
    );
  }
  Widget _inlineMessage(
      BuildContext context, String message, IconData icon, Color color) {
    return Container(
      width: double.infinity,
      padding: const EdgeInsets.all(12),
      decoration: BoxDecoration(
        color: color.withValues(alpha: 0.08),
        borderRadius: BorderRadius.circular(9),
        border: Border.all(color: color.withValues(alpha: 0.35)),
      ),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Icon(icon, size: 18, color: color),
          const SizedBox(width: 8),
          Expanded(child: Text(message, style: TextStyle(color: color))),
        ],
      ),
    );
  }

  String _definitionLabel(dynamic value) {
    final item = _asMap(value);
    final roots = _asList(item['componentRoots']).map((x) => '$x').toList();
    return '${item['kind'] ?? 'DEFINITION'}:${item['id'] ?? '?'}'
        '${roots.isEmpty ? '' : ' · roots: ${roots.join(', ')}'}';
  }

  String _referenceLabel(dynamic value) {
    final item = _asMap(value);
    final from =
        '${item['fromKind'] ?? 'definition'}:${item['from'] ?? '?'}';
    final to = '${item['toKind'] ?? 'target'}:${item['to'] ?? '?'}';
    final type = item['type'] == null ? '' : ' (${item['type']})';
    return '$from → $to$type';
  }

  String _componentEdgeLabel(dynamic value) {
    final item = _asMap(value);
    return '${item['from'] ?? '?'} → ${item['to'] ?? '?'}'
        '${item['version'] == null ? '' : ' @ ${item['version']}'}';
  }

  Map<String, dynamic> _asMap(Object? value) => value is Map
      ? Map<String, dynamic>.from(value)
      : const <String, dynamic>{};

  List<dynamic> _asList(Object? value) =>
      value is List ? value : const <dynamic>[];
}
