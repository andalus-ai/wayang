import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wayang_studio/core/theme.dart';
import 'package:wayang_studio/design_system/wds.dart';

void main() {
  group('WDS form controls', () {
    testWidgets('text field exposes label, hint and input callback',
        (tester) async {
      String? changed;
      await tester.pumpWidget(
        MaterialApp(
          theme: AppTheme.light(),
          home: Scaffold(
            body: WdsTextField(
              label: 'Project name',
              hint: 'Enter a name',
              onChanged: (value) => changed = value,
            ),
          ),
        ),
      );

      expect(find.text('Project name'), findsOneWidget);
      expect(find.text('Enter a name'), findsOneWidget);
      await tester.enterText(find.byType(TextFormField), 'Customer portal');
      expect(changed, 'Customer portal');
    });

    testWidgets('select field reports selected option changes', (tester) async {
      String? selected;
      await tester.pumpWidget(
        MaterialApp(
          theme: AppTheme.light(),
          home: Scaffold(
            body: WdsSelectField<String>(
              label: 'Environment',
              value: 'dev',
              options: const [
                WdsSelectOption(value: 'dev', label: 'Development'),
                WdsSelectOption(value: 'prod', label: 'Production'),
              ],
              onChanged: (value) => selected = value,
            ),
          ),
        ),
      );

      expect(find.text('Development'), findsOneWidget);
      await tester.tap(find.byType(DropdownButton<String>));
      await tester.pumpAndSettle();
      await tester.tap(find.text('Production').last);
      await tester.pumpAndSettle();
      expect(selected, 'prod');
    });

    testWidgets('checkbox and switch expose controlled values', (tester) async {
      bool checked = false;
      bool enabled = false;
      await tester.pumpWidget(
        MaterialApp(
          theme: AppTheme.light(),
          home: Scaffold(
            body: Column(
              children: [
                WdsCheckboxField(
                  title: 'Enable retries',
                  value: checked,
                  onChanged: (value) => checked = value ?? false,
                ),
                WdsSwitchField(
                  title: 'Publish changes',
                  value: enabled,
                  onChanged: (value) => enabled = value,
                ),
              ],
            ),
          ),
        ),
      );

      expect(find.text('Enable retries'), findsOneWidget);
      expect(find.text('Publish changes'), findsOneWidget);
      await tester.tap(find.byType(Checkbox));
      await tester.pump();
      expect(checked, isTrue);
      await tester.tap(find.byType(Switch));
      await tester.pump();
      expect(enabled, isTrue);
    });
  });

  group('WDS feedback and loading', () {
    testWidgets('alert renders semantic message and dismiss action',
        (tester) async {
      var dismissed = false;
      await tester.pumpWidget(
        MaterialApp(
          theme: AppTheme.light(),
          home: Scaffold(
            body: WdsAlert(
              tone: WdsAlertTone.warning,
              title: 'Connection interrupted',
              message: 'Check the server address and retry.',
              onDismiss: () => dismissed = true,
            ),
          ),
        ),
      );

      expect(find.text('Connection interrupted'), findsOneWidget);
      expect(find.text('Check the server address and retry.'), findsOneWidget);
      await tester.tap(find.byTooltip('Dismiss'));
      expect(dismissed, isTrue);
    });

    testWidgets('progress bar and skeleton render in dark theme',
        (tester) async {
      await tester.pumpWidget(
        MaterialApp(
          theme: AppTheme.dark(),
          home: const Scaffold(
            body: Column(
              children: [
                WdsProgressBar(value: 0.4, label: 'Upload progress'),
                WdsSkeleton(width: 120, height: 20),
              ],
            ),
          ),
        ),
      );

      expect(find.byType(LinearProgressIndicator), findsOneWidget);
      expect(find.byType(WdsSkeleton), findsOneWidget);
      expect(tester.getSize(find.byType(WdsSkeleton)), const Size(120, 20));
    });
  });
}
