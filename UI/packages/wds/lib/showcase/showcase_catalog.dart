import 'package:material_ui/material_ui.dart';
import 'package:wy_core/theme/tokens.dart';

import '../components/badge.dart';
import '../components/empty_state.dart';
import '../components/wds_button.dart';
import '../control/alert.dart';
import '../control/progress_bar.dart';
import '../control/select_field.dart';
import '../control/select_option.dart';
import '../control/skeleton.dart';
import '../control/text_fields.dart';
import 'showcase_example.dart';

/// Small starter catalog. Applications can provide their own examples and
/// extend this list without changing the showcase component.
class WdsShowcaseCatalog {
  WdsShowcaseCatalog._();

  static List<WdsShowcaseExample> get examples => [
    WdsShowcaseExample(
      title: 'Action buttons',
      category: 'Actions',
      description:
          'Semantic variants for primary, secondary and tertiary actions.',
      tags: const ['button', 'action', 'primary', 'secondary'],
      preview: const Wrap(
        alignment: WrapAlignment.center,
        spacing: WdsSpacing.sm,
        runSpacing: WdsSpacing.sm,
        children: [
          WdsButton(label: 'Create', onPressed: _noop),
          WdsButton(
            label: 'Preview',
            variant: WdsButtonVariant.secondary,
            onPressed: _noop,
          ),
          WdsButton(
            label: 'More',
            variant: WdsButtonVariant.tertiary,
            onPressed: _noop,
          ),
        ],
      ),
      code: """Wrap(
  spacing: WdsSpacing.sm,
  children: [
    WdsButton(label: 'Create', onPressed: onCreate),
    WdsButton(
      label: 'Preview',
      variant: WdsButtonVariant.secondary,
      onPressed: onPreview,
    ),
  ],
)""",
    ),
    WdsShowcaseExample(
      title: 'Status badges',
      category: 'Feedback',
      description:
          'Compact semantic status indicators for lists and detail views.',
      tags: const ['badge', 'status', 'success', 'warning', 'error'],
      preview: const Wrap(
        alignment: WrapAlignment.center,
        spacing: WdsSpacing.sm,
        runSpacing: WdsSpacing.sm,
        children: [
          WdsBadge(label: 'Published', tone: WdsBadgeTone.success),
          WdsBadge(label: 'Draft', tone: WdsBadgeTone.neutral),
          WdsBadge(label: 'Attention', tone: WdsBadgeTone.warning),
        ],
      ),
      code: """WdsBadge(
  label: 'Published',
  tone: WdsBadgeTone.success,
)""",
    ),
    WdsShowcaseExample(
      title: 'Text field',
      category: 'Forms',
      description:
          'Theme-aware text input with labels, hints and validation hooks.',
      tags: const ['input', 'text', 'form', 'field'],
      preview: const WdsTextField(
        label: 'Project name',
        hint: 'Enter a project name',
      ),
      code: """WdsTextField(
  label: 'Project name',
  hint: 'Enter a project name',
  onChanged: onNameChanged,
  validator: validateName,
)""",
    ),
    WdsShowcaseExample(
      title: 'Select field',
      category: 'Forms',
      description: 'Typed options with controlled selection and disabled option support.',
      tags: const ['dropdown', 'select', 'form'],
      preview: WdsSelectField<String>(
        label: 'Environment',
        value: 'dev',
        options: const [
          WdsSelectOption(value: 'dev', label: 'Development'),
          WdsSelectOption(value: 'prod', label: 'Production'),
        ],
        onChanged: _noopValue,
      ),
      code: """WdsSelectField<String>(
  label: 'Environment',
  value: environment,
  options: const [
    WdsSelectOption(value: 'dev', label: 'Development'),
    WdsSelectOption(value: 'prod', label: 'Production'),
  ],
  onChanged: onEnvironmentChanged,
)""",
    ),
    WdsShowcaseExample(
      title: 'Inline alerts',
      category: 'Feedback',
      description: 'Semantic feedback tones with optional action and dismiss affordances.',
      tags: const ['alert', 'notice', 'error', 'warning', 'success'],
      preview: const WdsAlert(
        tone: WdsAlertTone.success,
        title: 'Changes saved',
        message: 'Your project configuration is up to date.',
      ),
      code: """WdsAlert(
  tone: WdsAlertTone.success,
  title: 'Changes saved',
  message: 'Your project configuration is up to date.',
  action: TextButton(
    onPressed: onView,
    child: Text('View changes'),
  ),
)""",
    ),
    WdsShowcaseExample(
      title: 'Progress and skeletons',
      category: 'Feedback',
      description: 'Accessible determinate progress and decorative loading placeholders.',
      tags: const ['loading', 'skeleton', 'progress'],
      preview: const Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          WdsProgressBar(value: 0.68, label: 'Publishing'),
          SizedBox(height: WdsSpacing.md),
          WdsSkeleton(width: 180, height: 14),
          SizedBox(height: WdsSpacing.sm),
          WdsSkeleton(width: 120, height: 14),
        ],
      ),
      code: """WdsProgressBar(value: 0.68, label: 'Publishing');
WdsSkeleton(width: 180, height: 14);""",
    ),
    WdsShowcaseExample(
      title: 'Empty state',
      category: 'Feedback',
      description:
          'A consistent recovery-oriented state for empty catalogs and lists.',
      tags: const ['empty', 'placeholder', 'no data'],
      preview: const WdsEmptyState(
        icon: Icons.inbox_outlined,
        title: 'Nothing here yet',
        description: 'Create your first item to get started.',
      ),
      code: """WdsEmptyState(
  icon: Icons.inbox_outlined,
  title: 'Nothing here yet',
  description: 'Create your first item to get started.',
  action: WdsButton(
    label: 'Create item',
    onPressed: onCreate,
  ),
)""",
    ),
  ];
}

void _noop() {}
void _noopValue(Object? _) {}
