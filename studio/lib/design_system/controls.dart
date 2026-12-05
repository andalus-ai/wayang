import 'package:flutter/material.dart';

import 'semantic_colors.dart';
import 'tokens.dart';

/// A reusable, theme-aware text input for forms and configuration panels.
///
/// Validation and value ownership stay with the host through [controller],
/// [onChanged] and [validator].
class WdsTextField extends StatelessWidget {
  const WdsTextField({
    super.key,
    this.controller,
    this.label,
    this.hint,
    this.helperText,
    this.errorText,
    this.prefixIcon,
    this.suffixIcon,
    this.onChanged,
    this.validator,
    this.keyboardType,
    this.textInputAction,
    this.obscureText = false,
    this.enabled = true,
    this.autofocus = false,
    this.maxLines = 1,
    this.minLines,
    this.maxLength,
    this.readOnly = false,
    this.onSubmitted,
  }) : assert(maxLines == null || maxLines > 0);

  final TextEditingController? controller;
  final String? label;
  final String? hint;
  final String? helperText;
  final String? errorText;
  final Widget? prefixIcon;
  final Widget? suffixIcon;
  final ValueChanged<String>? onChanged;
  final FormFieldValidator<String>? validator;
  final TextInputType? keyboardType;
  final TextInputAction? textInputAction;
  final bool obscureText;
  final bool enabled;
  final bool autofocus;
  final int? maxLines;
  final int? minLines;
  final int? maxLength;
  final bool readOnly;
  final ValueChanged<String>? onSubmitted;

  @override
  Widget build(BuildContext context) {
    return TextFormField(
      controller: controller,
      enabled: enabled,
      autofocus: autofocus,
      readOnly: readOnly,
      obscureText: obscureText,
      keyboardType: keyboardType,
      textInputAction: textInputAction,
      maxLines: obscureText ? 1 : maxLines,
      minLines: minLines,
      maxLength: maxLength,
      onChanged: onChanged,
      validator: validator,
      onFieldSubmitted: onSubmitted,
      style: Theme.of(context).textTheme.bodyMedium,
      decoration: InputDecoration(
        labelText: label,
        hintText: hint,
        helperText: helperText,
        errorText: errorText,
        prefixIcon: prefixIcon,
        suffixIcon: suffixIcon,
        alignLabelWithHint: maxLines != null && maxLines! > 1,
      ),
    );
  }
}

/// An option displayed by [WdsSelectField].
@immutable
class WdsSelectOption<T> {
  const WdsSelectOption({
    required this.value,
    required this.label,
    this.enabled = true,
  });

  final T value;
  final String label;
  final bool enabled;
}

/// A controlled, theme-aware select field.
///
/// The selected value and changes are owned by the host feature.
class WdsSelectField<T> extends StatelessWidget {
  const WdsSelectField({
    super.key,
    required this.value,
    required this.options,
    required this.onChanged,
    this.label,
    this.hint,
    this.helperText,
    this.errorText,
    this.enabled = true,
  });

  final T? value;
  final List<WdsSelectOption<T>> options;
  final ValueChanged<T?>? onChanged;
  final String? label;
  final String? hint;
  final String? helperText;
  final String? errorText;
  final bool enabled;

  @override
  Widget build(BuildContext context) {
    return DropdownButtonFormField<T>(
      value: value,
      isExpanded: true,
      onChanged: enabled ? onChanged : null,
      items: [
        for (final option in options)
          DropdownMenuItem<T>(
            value: option.value,
            enabled: option.enabled,
            child: Text(option.label, overflow: TextOverflow.ellipsis),
          ),
      ],
      decoration: InputDecoration(
        labelText: label,
        hintText: hint,
        helperText: helperText,
        errorText: errorText,
      ),
    );
  }
}

/// A compact checkbox row with a consistent label and supporting description.
class WdsCheckboxField extends StatelessWidget {
  const WdsCheckboxField({
    super.key,
    required this.value,
    required this.onChanged,
    required this.title,
    this.subtitle,
    this.enabled = true,
    this.controlAffinity = ListTileControlAffinity.leading,
  });

  final bool value;
  final ValueChanged<bool?>? onChanged;
  final String title;
  final String? subtitle;
  final bool enabled;
  final ListTileControlAffinity controlAffinity;

  @override
  Widget build(BuildContext context) {
    return CheckboxListTile(
      value: value,
      onChanged: enabled ? onChanged : null,
      title: Text(title),
      subtitle: subtitle == null ? null : Text(subtitle!),
      controlAffinity: controlAffinity,
      contentPadding: EdgeInsets.zero,
      dense: true,
    );
  }
}

/// A compact switch row with a consistent label and supporting description.
class WdsSwitchField extends StatelessWidget {
  const WdsSwitchField({
    super.key,
    required this.value,
    required this.onChanged,
    required this.title,
    this.subtitle,
    this.enabled = true,
  });

  final bool value;
  final ValueChanged<bool>? onChanged;
  final String title;
  final String? subtitle;
  final bool enabled;

  @override
  Widget build(BuildContext context) {
    return SwitchListTile(
      value: value,
      onChanged: enabled ? onChanged : null,
      title: Text(title),
      subtitle: subtitle == null ? null : Text(subtitle!),
      contentPadding: EdgeInsets.zero,
      dense: true,
    );
  }
}

enum WdsAlertTone { neutral, info, success, warning, danger }

/// Inline feedback with a semantic tone and optional recovery action.
///
/// This widget presents feedback only; retry, dismissal and recovery behavior
/// remain owned by the host feature.
class WdsAlert extends StatelessWidget {
  const WdsAlert({
    super.key,
    required this.message,
    this.title,
    this.tone = WdsAlertTone.info,
    this.icon,
    this.action,
    this.onDismiss,
  });

  final String message;
  final String? title;
  final WdsAlertTone tone;
  final IconData? icon;
  final Widget? action;
  final VoidCallback? onDismiss;

  @override
  Widget build(BuildContext context) {
    final colors = WdsSemanticColors.of(context);
    final (foreground, background, defaultIcon) = switch (tone) {
      WdsAlertTone.neutral => (
          colors.textSecondary,
          colors.surfaceSubtle,
          Icons.info_outline_rounded,
        ),
      WdsAlertTone.info => (
          colors.info,
          colors.info.withValues(alpha: 0.09),
          Icons.info_outline_rounded,
        ),
      WdsAlertTone.success => (
          colors.success,
          colors.success.withValues(alpha: 0.09),
          Icons.check_circle_outline_rounded,
        ),
      WdsAlertTone.warning => (
          colors.warning,
          colors.warning.withValues(alpha: 0.10),
          Icons.warning_amber_rounded,
        ),
      WdsAlertTone.danger => (
          colors.danger,
          colors.danger.withValues(alpha: 0.09),
          Icons.error_outline_rounded,
        ),
    };

    return Semantics(
      liveRegion: true,
      child: Container(
        padding: const EdgeInsets.all(WdsSpacing.md),
        decoration: BoxDecoration(
          color: background,
          borderRadius: BorderRadius.circular(WdsRadius.md),
          border: Border.all(color: foreground.withValues(alpha: 0.24)),
        ),
        child: Row(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Icon(icon ?? defaultIcon, color: foreground, size: 20),
            const SizedBox(width: WdsSpacing.md),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  if (title != null) ...[
                    Text(
                      title!,
                      style: Theme.of(context).textTheme.titleSmall?.copyWith(
                            color: colors.textPrimary,
                          ),
                    ),
                    const SizedBox(height: WdsSpacing.xxs),
                  ],
                  Text(
                    message,
                    style: Theme.of(context).textTheme.bodySmall?.copyWith(
                          color: colors.textSecondary,
                        ),
                  ),
                  if (action != null) ...[
                    const SizedBox(height: WdsSpacing.sm),
                    Align(alignment: Alignment.centerLeft, child: action!),
                  ],
                ],
              ),
            ),
            if (onDismiss != null) ...[
              const SizedBox(width: WdsSpacing.xs),
              IconButton(
                tooltip: 'Dismiss',
                visualDensity: VisualDensity.compact,
                constraints: const BoxConstraints(minWidth: 32, minHeight: 32),
                padding: EdgeInsets.zero,
                onPressed: onDismiss,
                icon: const Icon(Icons.close_rounded, size: 18),
              ),
            ],
          ],
        ),
      ),
    );
  }
}

/// A determinate or indeterminate progress bar with optional accessible label.
class WdsProgressBar extends StatelessWidget {
  const WdsProgressBar({
    super.key,
    this.value,
    this.label,
    this.minHeight = 6,
    this.color,
  }) : assert(value == null || (value >= 0 && value <= 1));

  final double? value;
  final String? label;
  final double minHeight;
  final Color? color;

  @override
  Widget build(BuildContext context) {
    final colors = WdsSemanticColors.of(context);
    return Semantics(
      label: label,
      value: value == null ? null : '${(value! * 100).round()}%',
      child: ClipRRect(
        borderRadius: BorderRadius.circular(WdsRadius.pill),
        child: LinearProgressIndicator(
          value: value,
          minHeight: minHeight,
          color: color ?? Theme.of(context).colorScheme.primary,
          backgroundColor: colors.surfaceSubtle,
        ),
      ),
    );
  }
}

/// A static, decorative placeholder for predictable page and card layouts.
class WdsSkeleton extends StatelessWidget {
  const WdsSkeleton({
    super.key,
    this.width,
    this.height = 16,
    this.radius = WdsRadius.sm,
  });

  final double? width;
  final double height;
  final double radius;

  @override
  Widget build(BuildContext context) {
    final colors = WdsSemanticColors.of(context);
    return ExcludeSemantics(
      child: Container(
        width: width,
        height: height,
        decoration: BoxDecoration(
          color: colors.surfaceSubtle,
          borderRadius: BorderRadius.circular(radius),
        ),
      ),
    );
  }
}
