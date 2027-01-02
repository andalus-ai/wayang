import 'package:flutter_test/flutter_test.dart';
import 'package:wy_definition/agent_blueprint/agent_guardrails_mutations.dart';

void main() {
  test(
    'updates canonical guardrails and preserves unrelated option fields',
    () {
      final document = <String, dynamic>{
        'id': 'support',
        'options': {
          'persona': {'role': 'Support', 'futurePersonaField': true},
          'memory': {'store': 'pgvector'},
          'guardrails': {
            'maxOutputChars': 1200,
            'futureGuardrailField': 'keep',
          },
          'futureOption': 7,
        },
        'futureDocumentField': {'keep': true},
      };

      expect(
        updateBlueprintGuardrails(
          document,
          maxOutputChars: '2500',
          redact: ['phone', 'email'],
          blockedTerms: 'internal only\nconfidential',
        ),
        isTrue,
      );

      final options = document['options'] as Map;
      expect(options['persona'], {
        'role': 'Support',
        'futurePersonaField': true,
      });
      expect(options['memory'], {'store': 'pgvector'});
      expect(options['futureOption'], 7);
      expect(options['guardrails'], {
        'maxOutputChars': 2500,
        'redact': ['email', 'phone'],
        'blockedTerms': ['internal only', 'confidential'],
        'futureGuardrailField': 'keep',
      });
      expect(document['futureDocumentField'], {'keep': true});
    },
  );

  test('removes empty guardrails so runtime defaults apply', () {
    final document = <String, dynamic>{
      'options': {
        'persona': {'role': 'Support'},
        'guardrails': {
          'redact': ['email'],
        },
      },
    };
    expect(
      updateBlueprintGuardrails(
        document,
        maxOutputChars: '',
        redact: const [],
        blockedTerms: '',
      ),
      isTrue,
    );
    expect(document, {
      'options': {
        'persona': {'role': 'Support'},
      },
    });
  });

  test(
    'rejects invalid limits, redaction kinds and term counts atomically',
    () {
      final original = <String, dynamic>{
        'options': {
          'guardrails': {
            'maxOutputChars': 1200,
            'redact': ['email'],
          },
        },
        'keep': true,
      };
      for (final invalid in [
        {
          'maxOutputChars': '100001',
          'redact': ['phone'],
          'blockedTerms': 'ok',
        },
        {
          'maxOutputChars': '10',
          'redact': ['address'],
          'blockedTerms': 'ok',
        },
        {
          'maxOutputChars': '10',
          'redact': ['phone'],
          'blockedTerms': List.filled(101, 'x').join(),
        },
        {
          'maxOutputChars': '10',
          'redact': ['phone'],
          'blockedTerms': List.filled(51, 'x').join('\n'),
        },
      ]) {
        final document = <String, dynamic>{
          'options': {
            'guardrails': {
              'maxOutputChars': 1200,
              'redact': ['email'],
            },
          },
          'keep': true,
        };
        expect(
          updateBlueprintGuardrails(
            document,
            maxOutputChars: invalid['maxOutputChars'] as String,
            redact: (invalid['redact'] as List).cast<String>(),
            blockedTerms: invalid['blockedTerms'] as String,
          ),
          isFalse,
        );
        expect(document, original);
      }
    },
  );

  test('rejects malformed options and guardrails containers without replacing them', () {
    final malformedOptions = <String, dynamic>{'options': 'legacy'};
    expect(
      updateBlueprintGuardrails(
        malformedOptions,
        maxOutputChars: '100',
        redact: const [],
        blockedTerms: '',
      ),
      isFalse,
    );
    expect(malformedOptions, {'options': 'legacy'});

    final malformedGuardrails = <String, dynamic>{
      'options': {'guardrails': []},
    };
    expect(
      updateBlueprintGuardrails(
        malformedGuardrails,
        maxOutputChars: '100',
        redact: const [],
        blockedTerms: '',
      ),
      isFalse,
    );
    expect(malformedGuardrails, {
      'options': {'guardrails': []},
    });
  });
}
