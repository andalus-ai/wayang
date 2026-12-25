import 'package:material_ui/material_ui.dart';

/// Semantic surface and text roles shared by every Wayang Studio mode.
///
/// Components should use these roles instead of choosing colors based on a
/// feature or a specific light/dark implementation. The extension is
/// deliberately presentation-only and contains no feature or runtime state.
@immutable
class WdsSemanticColors extends ThemeExtension<WdsSemanticColors> {
  const WdsSemanticColors({
    required this.canvas,
    required this.surface,
    required this.surfaceSubtle,
    required this.surfaceRaised,
    required this.border,
    required this.borderStrong,
    required this.textPrimary,
    required this.textSecondary,
    required this.textMuted,
    required this.focus,
    required this.success,
    required this.warning,
    required this.danger,
    required this.info,
  });

  final Color canvas;
  final Color surface;
  final Color surfaceSubtle;
  final Color surfaceRaised;
  final Color border;
  final Color borderStrong;
  final Color textPrimary;
  final Color textSecondary;
  final Color textMuted;
  final Color focus;
  final Color success;
  final Color warning;
  final Color danger;
  final Color info;

  static const light = WdsSemanticColors(
    canvas: Color(0xFFF7F8FC),
    surface: Color(0xFFFFFFFF),
    surfaceSubtle: Color(0xFFF1F3F9),
    surfaceRaised: Color(0xFFFFFFFF),
    border: Color(0xFFE1E5EF),
    borderStrong: Color(0xFFC8CEDD),
    textPrimary: Color(0xFF171D2B),
    textSecondary: Color(0xFF626B7B),
    textMuted: Color(0xFF8991A2),
    focus: Color(0xFF8178F2),
    success: Color(0xFF16865B),
    warning: Color(0xFF9A6200),
    danger: Color(0xFFC63E55),
    info: Color(0xFF286AC8),
  );

  static const dark = WdsSemanticColors(
    canvas: Color(0xFF171B2B),
    surface: Color(0xFF20263A),
    surfaceSubtle: Color(0xFF252C40),
    surfaceRaised: Color(0xFF2B334A),
    border: Color(0xFF343D55),
    borderStrong: Color(0xFF46516D),
    textPrimary: Color(0xFFF4F5FA),
    textSecondary: Color(0xFFB0B9CC),
    textMuted: Color(0xFF8792AA),
    focus: Color(0xFF9B92FF),
    success: Color(0xFF48C58B),
    warning: Color(0xFFFFC45C),
    danger: Color(0xFFFF788D),
    info: Color(0xFF79B4FF),
  );

  /// Returns the active semantic palette, with a safe brightness fallback.
  static WdsSemanticColors of(BuildContext context) {
    final theme = Theme.of(context);
    return theme.extension<WdsSemanticColors>() ??
        (theme.brightness == Brightness.dark ? dark : light);
  }

  @override
  WdsSemanticColors copyWith({
    Color? canvas,
    Color? surface,
    Color? surfaceSubtle,
    Color? surfaceRaised,
    Color? border,
    Color? borderStrong,
    Color? textPrimary,
    Color? textSecondary,
    Color? textMuted,
    Color? focus,
    Color? success,
    Color? warning,
    Color? danger,
    Color? info,
  }) {
    return WdsSemanticColors(
      canvas: canvas ?? this.canvas,
      surface: surface ?? this.surface,
      surfaceSubtle: surfaceSubtle ?? this.surfaceSubtle,
      surfaceRaised: surfaceRaised ?? this.surfaceRaised,
      border: border ?? this.border,
      borderStrong: borderStrong ?? this.borderStrong,
      textPrimary: textPrimary ?? this.textPrimary,
      textSecondary: textSecondary ?? this.textSecondary,
      textMuted: textMuted ?? this.textMuted,
      focus: focus ?? this.focus,
      success: success ?? this.success,
      warning: warning ?? this.warning,
      danger: danger ?? this.danger,
      info: info ?? this.info,
    );
  }

  @override
  WdsSemanticColors lerp(
    covariant ThemeExtension<WdsSemanticColors>? other,
    double t,
  ) {
    if (other is! WdsSemanticColors) return this;
    return WdsSemanticColors(
      canvas: Color.lerp(canvas, other.canvas, t)!,
      surface: Color.lerp(surface, other.surface, t)!,
      surfaceSubtle: Color.lerp(surfaceSubtle, other.surfaceSubtle, t)!,
      surfaceRaised: Color.lerp(surfaceRaised, other.surfaceRaised, t)!,
      border: Color.lerp(border, other.border, t)!,
      borderStrong: Color.lerp(borderStrong, other.borderStrong, t)!,
      textPrimary: Color.lerp(textPrimary, other.textPrimary, t)!,
      textSecondary: Color.lerp(textSecondary, other.textSecondary, t)!,
      textMuted: Color.lerp(textMuted, other.textMuted, t)!,
      focus: Color.lerp(focus, other.focus, t)!,
      success: Color.lerp(success, other.success, t)!,
      warning: Color.lerp(warning, other.warning, t)!,
      danger: Color.lerp(danger, other.danger, t)!,
      info: Color.lerp(info, other.info, t)!,
    );
  }
}
