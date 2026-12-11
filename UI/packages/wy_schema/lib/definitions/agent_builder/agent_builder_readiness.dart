part of '../agent_builder.dart';

/// A read-only summary of fields already present in the canonical draft.
///
/// This is deliberately a completeness hint, not a readiness or connectivity
/// check. It must never imply that a model, tool, credential or permission works.
Widget _setupOverview(Map<String, dynamic> doc) {
  final name = doc['name'] is String && (doc['name'] as String).trim().isNotEmpty;
  final model = doc['model'] is String && (doc['model'] as String).trim().isNotEmpty;
  final systemPrompt = doc['systemPrompt'] is String &&
      (doc['systemPrompt'] as String).trim().isNotEmpty;
  final options = doc['options'] is Map
      ? doc['options'] as Map
      : const <Object?, Object?>{};
  final persona = options['persona'] is Map
      ? options['persona'] as Map
      : const <Object?, Object?>{};
  final hasPersona = ['role', 'tone', 'language'].any((key) =>
      persona[key] is String && (persona[key] as String).trim().isNotEmpty);
  final hasInstructions = systemPrompt || hasPersona;
  final configuredCore = [name, model, hasInstructions].where((value) => value).length;
  final capabilityCount = readTools(doc).length + readSkills(doc).length;

  Widget item({
    required String title,
    required String detail,
    required bool configured,
    bool optional = false,
  }) {
    final color = configured ? AppColors.primaryBright : AppColors.textMutedDark;
    return Padding(
      padding: const EdgeInsets.symmetric(vertical: 5),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Icon(
            configured
                ? Icons.check_circle_outline_rounded
                : Icons.radio_button_unchecked_rounded,
            size: 17,
            color: color,
          ),
          const SizedBox(width: 8),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(title, style: const TextStyle(fontSize: 12, fontWeight: FontWeight.w600)),
                Text(detail, style: const TextStyle(fontSize: 11, color: AppColors.textMutedDark)),
              ],
            ),
          ),
          Text(
            optional && !configured ? 'Optional' : configured ? 'Set' : 'Not set',
            style: TextStyle(fontSize: 10, color: color, fontWeight: FontWeight.w600),
          ),
        ],
      ),
    );
  }

  return Card(
    key: const ValueKey('agent-setup-overview'),
    margin: EdgeInsets.zero,
    child: Padding(
      padding: const EdgeInsets.all(12),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              const Icon(Icons.fact_check_outlined, size: 17),
              const SizedBox(width: 8),
              const Expanded(
                child: Text('Draft setup overview', style: TextStyle(fontSize: 13, fontWeight: FontWeight.w700)),
              ),
              Text(
                '$configuredCore of 3 core details set',
                style: const TextStyle(fontSize: 11, color: AppColors.textMutedDark),
              ),
            ],
          ),
          const SizedBox(height: 6),
          item(
            title: 'Agent name',
            detail: 'A name helps identify this agent in your workspace.',
            configured: name,
          ),
          item(
            title: 'Model reference',
            detail: model
                ? 'A model identifier is saved; availability is not checked here.'
                : 'Choose a model identifier in Behavior.',
            configured: model,
          ),
          item(
            title: 'Behavior instructions',
            detail: 'Add a system prompt or persona details to guide responses.',
            configured: hasInstructions,
          ),
          item(
            title: 'Capabilities',
            detail: capabilityCount == 0
                ? 'No tools or skills are attached yet.'
                : '$capabilityCount tool${capabilityCount == 1 ? '' : 's'} and skill${capabilityCount == 1 ? '' : 's'} referenced.',
            configured: capabilityCount > 0,
            optional: true,
          ),
          const Divider(height: 14),
          const Text(
            'Completeness hints only. This does not verify model availability, tool connectivity, credentials, permissions, runtime behavior or server validation.',
            style: TextStyle(fontSize: 10, color: AppColors.textMutedDark),
          ),
        ],
      ),
    ),
  );
}
