import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:wy_definition/agent_blueprint/agent_guardrails_inspector.dart';
import 'package:wy_definition/agent_blueprint/agent_model.dart';

void main() {
  testWidgets('applies output limits, redaction and blocked terms explicitly', (
    tester,
  ) async {
    String? appliedMaxOutputChars;
    List<String>? appliedRedact;
    String? appliedBlockedTerms;
    const node = AgentNode(
      id: 'guardrails',
      title: 'Guardrails',
      description: 'Output protections configured',
      zone: AgentZone.trust,
      kind: AgentNodeKind.guardrails,
      guardrailMaxOutputChars: 1200,
      guardrailRedact: ['email'],
      guardrailBlockedTerms: ['internal only'],
    );

    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: AgentGuardrailsInspector(
            node: node,
            onChanged:
                ({
                  required maxOutputChars,
                  required redact,
                  required blockedTerms,
                }) {
                  appliedMaxOutputChars = maxOutputChars;
                  appliedRedact = redact;
                  appliedBlockedTerms = blockedTerms;
                },
          ),
        ),
      ),
    );

    await tester.enterText(
      find.byKey(const ValueKey('blueprint-guardrails-max-output')),
      '2400',
    );
    await tester.tap(find.byKey(const ValueKey('blueprint-redact-phone')));
    await tester.enterText(
      find.byKey(const ValueKey('blueprint-guardrails-blocked-terms')),
      'internal only\nprivate',
    );
    await tester.tap(find.byKey(const ValueKey('blueprint-apply-guardrails')));
    await tester.pump();

    expect(appliedMaxOutputChars, '2400');
    expect(appliedRedact, ['email', 'phone']);
    expect(appliedBlockedTerms, 'internal only\nprivate');
  });

  testWidgets('does not apply invalid output limits', (tester) async {
    var applied = false;
    const node = AgentNode(
      id: 'guardrails',
      title: 'Guardrails',
      description: 'No output protections',
      zone: AgentZone.trust,
      kind: AgentNodeKind.guardrails,
    );

    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: AgentGuardrailsInspector(
            node: node,
            onChanged:
                ({
                  required maxOutputChars,
                  required redact,
                  required blockedTerms,
                }) {
                  applied = true;
                },
          ),
        ),
      ),
    );

    await tester.enterText(
      find.byKey(const ValueKey('blueprint-guardrails-max-output')),
      '100001',
    );
    await tester.tap(find.byKey(const ValueKey('blueprint-apply-guardrails')));
    await tester.pump();

    expect(applied, isFalse);
    expect(find.textContaining('1 to 100000'), findsOneWidget);
  });
}
