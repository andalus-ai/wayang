import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wayang_studio/features/api/wem_error_presentation.dart';
import 'package:wayang_studio/features/release/models/release_form.dart';
import 'package:wayang_studio/features/release/widgets/release_center_panel.dart';

void main() {
  Widget buildPanel({String? error, WemErrorPresentation? failure}) {
    return MaterialApp(
      home: Scaffold(
        body: SingleChildScrollView(
          child: ReleaseCenterPanel(
            projectItems: const [],
            selectedProjectId: null,
            onProjectChanged: (_) {},
            form: const ReleaseForm(),
            onFormChanged: (_) {},
            onPlan: () {},
            onDownload: () async {},
            downloading: false,
            busy: false,
            plan: null,
            error: error,
            failure: failure,
            baseUrl: 'http://localhost:8080',
          ),
        ),
      ),
    );
  }

  testWidgets('renders structured preview failure diagnostics and reference',
      (tester) async {
    const failure = WemErrorPresentation(
      title: 'Release preview failed',
      message: 'The selected definition is invalid.',
      severity: 'ERROR',
      retryable: false,
      fieldErrors: [
        WemPresentedFieldError(
          field: 'definitions[0].version',
          message: 'Publish a valid definition version.',
        ),
      ],
      details: [],
      hint: null,
      traceReference: 'trace-preview-123',
      correlationId: 'corr-preview-456',
    );

    await tester.pumpWidget(buildPanel(failure: failure));

    expect(find.text('Release preview failed'), findsOneWidget);
    expect(find.text('ERROR'), findsOneWidget);
    expect(find.text('The selected definition is invalid. Reference: trace-preview-123'),
        findsOneWidget);
    expect(find.text(
      'definitions[0].version: Publish a valid definition version.',
    ), findsOneWidget);
    expect(find.text('The server marks this operation as non-retryable.'),
        findsOneWidget);
  });

  testWidgets('keeps the legacy plain-text preview error path', (tester) async {
    await tester.pumpWidget(buildPanel(error: 'Preview request failed'));

    expect(find.text('Preview request failed'), findsOneWidget);
    expect(find.text('Release preview failed'), findsNothing);
  });
}
