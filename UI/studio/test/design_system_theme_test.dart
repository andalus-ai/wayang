import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wayang_studio/core/theme.dart';
import 'package:wayang_studio/design_system/semantic_colors.dart';

void main() {
  // These tests exercise theme semantics, not external font delivery.
  // Disable Google Fonts explicitly so CI does not need network access or
  // bundled font assets.
  group('WdsSemanticColors', () {
    test('provides distinct light and dark semantic palettes', () {
      expect(
          WdsSemanticColors.light.canvas, isNot(WdsSemanticColors.dark.canvas));
      expect(WdsSemanticColors.light.textPrimary,
          isNot(WdsSemanticColors.dark.textPrimary));
      expect(WdsSemanticColors.light.success, isNotNull);
      expect(WdsSemanticColors.dark.danger, isNotNull);
    });

    test('copies only the requested semantic role', () {
      final updated = WdsSemanticColors.light.copyWith(
        surface: const Color(0xFFFAFAFA),
      );

      expect(updated.surface, const Color(0xFFFAFAFA));
      expect(updated.canvas, WdsSemanticColors.light.canvas);
      expect(updated.textPrimary, WdsSemanticColors.light.textPrimary);
    });

    test('interpolates semantic colors between themes', () {
      final middle = WdsSemanticColors.light.lerp(WdsSemanticColors.dark, 0.5);

      expect(middle.canvas, isNot(WdsSemanticColors.light.canvas));
      expect(middle.canvas, isNot(WdsSemanticColors.dark.canvas));
    });

    test('is registered by both application themes', () {
      expect(
        AppTheme.light(useGoogleFonts: false).extension<WdsSemanticColors>(),
        WdsSemanticColors.light,
      );
      expect(
        AppTheme.dark(useGoogleFonts: false).extension<WdsSemanticColors>(),
        WdsSemanticColors.dark,
      );
    });

    testWidgets('resolves semantic colors from the active theme',
        (tester) async {
      late WdsSemanticColors resolved;

      await tester.pumpWidget(
        MaterialApp(
          theme: AppTheme.light(useGoogleFonts: false),
          home: Builder(
            builder: (context) {
              resolved = WdsSemanticColors.of(context);
              return const SizedBox();
            },
          ),
        ),
      );

      expect(resolved, WdsSemanticColors.light);
    });
  });
}
