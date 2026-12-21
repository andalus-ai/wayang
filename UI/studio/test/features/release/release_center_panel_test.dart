import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wayang_studio/features/api/wem_error_presentation.dart';
import 'package:wayang_studio/features/release/models/release_form.dart';
import 'package:wayang_studio/features/release/models/release_plan.dart';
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
    expect(
      find.byWidgetPredicate((widget) =>
          widget is SelectableText &&
          widget.data == 'The selected definition is invalid.\\nReference: trace-preview-123'),
      findsOneWidget,
    );
    expect(find.text(
      'definitions[0].version: Publish a valid definition version.',
    ), findsOneWidget);
    expect(find.text('The server marks this operation as non-retryable.'),
        findsOneWidget);
  });

  testWidgets('shows archive-generation errors separately from preview failures', (tester) async {
    // The archive error belongs to the download section, not the preview state.
    await tester.pumpWidget(MaterialApp(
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
            plan: const ReleasePlan(
              target: 'SERVICE', artifactId: 'demo', version: '1.0.0',
              processes: [], components: [], connectors: [], usesAgents: false,
              requiredSecrets: [], requiredConfig: [], files: [], notes: [],
              bundleSha256: ''),
            error: null,
            downloadError: 'Archive generation failed.',
            baseUrl: 'http://localhost:8080',
          ),
        ),
      ),
    ));
    expect(find.text('Archive generation failed.'), findsOneWidget);
    expect(find.text('Release preview failed'), findsNothing);
  });

  testWidgets('keeps the legacy plain-text preview error path', (tester) async {
    await tester.pumpWidget(buildPanel(error: 'Preview request failed'));

    expect(find.text('Preview request failed'), findsOneWidget);
    expect(find.text('Release preview failed'), findsNothing);
  });
}
