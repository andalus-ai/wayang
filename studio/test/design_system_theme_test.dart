import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:google_fonts/google_fonts.dart';
import 'package:wayang_studio/core/theme.dart';
import 'package:wayang_studio/design_system/semantic_colors.dart';

void main() {
  // Theme construction must remain deterministic and offline in CI. The app
  // uses Manrope at runtime, but these tests verify semantic theme extensions,
  // not network font delivery.
  setUpAll(() {
    GoogleFonts.config.allowRuntimeFetching = false;
  });

  group('WdsSemanticColors', () {
    test('provides distinct light and dark semantic palettes', () {
      expect(WdsSemanticColors.light.canvas, isNot(WdsSemanticColors.dark.canvas));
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
        AppTheme.light().extension<WdsSemanticColors>(),
        WdsSemanticColors.light,
      );
      expect(
        AppTheme.dark().extension<WdsSemanticColors>(),
        WdsSemanticColors.dark,
      );
    });

    testWidgets('resolves semantic colors from the active theme',
        (tester) async {
      late WdsSemanticColors resolved;

      await tester.pumpWidget(
        MaterialApp(
          theme: AppTheme.light(),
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
