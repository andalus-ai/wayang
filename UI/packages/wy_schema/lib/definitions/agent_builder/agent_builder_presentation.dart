part of '../agent_builder.dart';

mixin _AgentBuilderPresentation on _AgentBuilderStateBase {

  Widget _runtimeLimits(Map<String, dynamic> doc) => ExpansionTile(
        key: const ValueKey('agent-runtime-limits'),
        tilePadding: const EdgeInsets.symmetric(horizontal: 2),
        childrenPadding: const EdgeInsets.only(left: 12, right: 12, bottom: 8),
        title: const Text('Runtime limits',
            style: TextStyle(fontWeight: FontWeight.w700, fontSize: 13)),
        subtitle: const Text(
            'Advanced execution controls · defaults are applied when omitted'),
        children: [
          Row(children: [
            Expanded(
                child: this._field('maxSteps', doc['maxSteps'], 'Max steps (1-50)',
                    (v) => _put(withInt(_doc ?? doc, 'maxSteps', v, 1, 50)),
                    number: true)),
            const SizedBox(width: 12),
            Expanded(
                child: this._field(
                    'timeoutSeconds',
                    doc['timeoutSeconds'],
                    'Timeout seconds (1-3600)',
                    (v) => _put(
                        withInt(_doc ?? doc, 'timeoutSeconds', v, 1, 3600)),
                    number: true)),
          ]),
        ],
      );

  /// A consistent visual hierarchy for the long-form agent editor.
  /// Section labels remain plain text so existing forms and accessibility semantics stay intact.
  Widget _section(String title) {
    final lower = title.toLowerCase();
    final icon = lower.startsWith('basics')
        ? Icons.badge_outlined
        : lower.startsWith('persona')
            ? Icons.person_outline_rounded
            : lower.startsWith('instructions')
                ? Icons.subject_rounded
                : lower.startsWith('guardrails')
                    ? Icons.shield_outlined
                    : lower.startsWith('skills')
                        ? Icons.menu_book_outlined
                        : lower.startsWith('tools')
                            ? Icons.extension_outlined
                            : lower.startsWith('needs')
                                ? Icons.link_rounded
                                : Icons.tune_rounded;
    final description = lower.startsWith('basics')
        ? 'Give your agent a name and choose its model'
        : lower.startsWith('persona')
            ? 'Define its role, tone, language and boundaries'
            : lower.startsWith('instructions')
                ? 'Describe how it should behave and respond'
                : lower.startsWith('guardrails')
                    ? 'Set output limits and sensitive-data handling'
                    : lower.startsWith('skills')
                        ? 'Attach reusable instructions and capabilities'
                        : lower.startsWith('tools')
                            ? 'Choose the actions the agent can use'
                            : lower.startsWith('needs')
                                ? 'Declare connector requirements for this skill'
                                : '';
    return Container(
      key: ValueKey('agent-section-${lower.split(' ').first}'),
      margin: const EdgeInsets.only(top: 20, bottom: 8),
      padding: const EdgeInsets.only(bottom: 9),
      decoration: const BoxDecoration(
        border: Border(bottom: BorderSide(color: AppColors.darkBorder)),
      ),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Container(
            width: 30,
            height: 30,
            decoration: BoxDecoration(
              color: AppColors.primary.withValues(alpha: 0.14),
              borderRadius: BorderRadius.circular(8),
            ),
            child: Icon(icon, size: 16, color: AppColors.primaryBright),
          ),
          const SizedBox(width: 10),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(title,
                    style: const TextStyle(
                        fontWeight: FontWeight.w700, fontSize: 13)),
                if (description.isNotEmpty) ...[
                  const SizedBox(height: 2),
                  Text(description,
                      style: const TextStyle(
                          fontSize: 11, color: AppColors.textMutedDark)),
                ],
              ],
            ),
          ),
        ],
      ),
    );
  }

  Widget _field(
      String name, Object? value, String label, void Function(String) onChanged,
      {int lines = 1, bool number = false}) {
    return Padding(
      padding: const EdgeInsets.only(bottom: 8),
      child: TextFormField(
        key: ValueKey('$name-$_epoch'),
        initialValue: value == null ? '' : '$value',
        minLines: lines,
        maxLines: lines == 1 ? 1 : lines + 4,
        keyboardType: number ? TextInputType.number : null,
        decoration: InputDecoration(
            labelText: label,
            isDense: true,
            border: const OutlineInputBorder()),
        onChanged: onChanged,
      ),
    );
  }

  Widget _preview(String composed) => Container(
        width: double.infinity,
        margin: const EdgeInsets.only(top: 4),
        padding: const EdgeInsets.all(10),
        decoration: BoxDecoration(
            border: Border.all(
                color: AppColors.textMutedDark.withValues(alpha: 0.4)),
            borderRadius: BorderRadius.circular(6)),
        child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
          const Text(
              'What the model is told (placeholders are filled in at run time)',
              style: TextStyle(fontSize: 11, color: AppColors.textMutedDark)),
          const SizedBox(height: 4),
          SelectableText(composed.isEmpty ? '(nothing yet)' : composed,
              style: const TextStyle(fontFamily: 'monospace', fontSize: 12)),
        ]),
      );
}
