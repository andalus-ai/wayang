import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wy_network/api/wem_error_presentation.dart';
import 'package:wy_release/release/models/release_form.dart';
import 'package:wy_release/release/models/release_plan.dart';
import 'package:wy_release/release/widgets/release_center_panel.dart';

void main() {
  Widget buildPanel(
      {String? error, WemErrorPresentation? failure, ReleasePlan? plan}) {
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
            plan: plan,
            error: error,
            failure: failure,
            baseUrl: 'http://localhost:8080',
          ),
        ),
      ),
    );
  }

  testWidgets('renders publisher-backed supported delegation assessment',
      (tester) async {
    const plan = ReleasePlan(
      target: 'SERVICE',
      artifactId: 'demo',
      version: '1.0.0',
      processes: [],
      components: [],
      connectors: [],
      usesAgents: true,
      requiredSecrets: [],
      requiredConfig: [],
      files: [],
      notes: [],
      bundleSha256: '',
      agentDelegation: {
        'status': 'SUPPORTED',
        'target': 'SERVICE',
        'runtimePath': 'wayang-embed/EmbeddedRuntime',
        'reason': 'Generated service uses the embedded agent tool loop.',
        'evidence':
            'GeneratedReleaseRunsTest verifies a parent calling a child.',
      },
    );

    await tester.pumpWidget(buildPanel(plan: plan));

    expect(find.text('Agent delegation compatibility'), findsOneWidget);
    expect(find.text('Supported'), findsOneWidget);
    expect(find.text('SERVICE'), findsWidgets);
    expect(find.text('wayang-embed/EmbeddedRuntime'), findsOneWidget);
    expect(find.textContaining('GeneratedReleaseRunsTest'), findsOneWidget);
    expect(find.textContaining('not been verified against'), findsNothing);
  });

  testWidgets('clearly marks Gamelan delegation as unverified', (tester) async {
    const plan = ReleasePlan(
      target: 'GAMELAN',
      artifactId: 'demo',
      version: '1.0.0',
      processes: [],
      components: [],
      connectors: [],
      usesAgents: true,
      requiredSecrets: [],
      requiredConfig: [],
      files: [],
      notes: [],
      bundleSha256: '',
      agentDelegation: {
        'status': 'UNVERIFIED',
        'target': 'GAMELAN',
        'engine': 'REMOTE',
        'runtimePath': 'wayang-gamelan-worker/ReleaseComponents',
        'reason':
            'Generated worker has not been verified against a live Gamelan deployment.',
        'evidence': 'ReleaseComponentsSubAgentsTest exercises worker wiring.',
      },
    );

    await tester.pumpWidget(buildPanel(plan: plan));

    expect(find.text('Unverified'), findsOneWidget);
    expect(find.text('REMOTE'), findsOneWidget);
    expect(find.textContaining('Do not treat it as production-verified'),
        findsOneWidget);
  });

  testWidgets('does not invent delegation status when publisher omits it',
      (tester) async {
    const plan = ReleasePlan(
      target: 'STANDALONE',
      artifactId: 'demo',
      version: '1.0.0',
      processes: [],
      components: [],
      connectors: [],
      usesAgents: false,
      requiredSecrets: [],
      requiredConfig: [],
      files: [],
      notes: [],
      bundleSha256: '',
    );

    await tester.pumpWidget(buildPanel(plan: plan));

    expect(find.text('Agent delegation compatibility'), findsNothing);
    expect(find.text('Supported'), findsNothing);
    expect(find.text('Unverified'), findsNothing);
  });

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
          widget.data ==
              'The selected definition is invalid.\nReference: trace-preview-123'),
      findsOneWidget,
    );
    expect(
        find.text(
          'definitions[0].version: Publish a valid definition version.',
        ),
        findsOneWidget);
    expect(find.text('The server marks this operation as non-retryable.'),
        findsOneWidget);
  });

  testWidgets(
      'shows archive-generation errors separately from preview failures',
      (tester) async {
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
                target: 'SERVICE',
                artifactId: 'demo',
                version: '1.0.0',
                processes: [],
                components: [],
                connectors: [],
                usesAgents: false,
                requiredSecrets: [],
                requiredConfig: [],
                files: [],
                notes: [],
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
