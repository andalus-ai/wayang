import 'package:flutter_test/flutter_test.dart';
import 'package:wy_definition/agent_blueprint/agent_blueprint_runtime_mutations.dart';

void main() {
  test('writes bounded optional limits and preserves unknown fields', () {
    final document = <String, dynamic>{
      'maxSteps': 8,
      'timeoutSeconds': 120,
      'runtimeHints': {'keep': true},
      'options': {'custom': 'preserve'},
    };

    expect(
      updateBlueprintRuntimeLimits(
        document,
        maxSteps: '50',
        timeoutSeconds: '3600',
      ),
      isTrue,
    );
    expect(document, {
      'maxSteps': 50,
      'timeoutSeconds': 3600,
      'runtimeHints': {'keep': true},
      'options': {'custom': 'preserve'},
    });
  });

  test('empty values remove only the corresponding optional fields', () {
    final document = <String, dynamic>{
      'maxSteps': 12,
      'timeoutSeconds': 60,
      'other': true,
    };

    expect(
      updateBlueprintRuntimeLimits(
        document,
        maxSteps: '',
        timeoutSeconds: '60',
      ),
      isTrue,
    );
    expect(document, {'timeoutSeconds': 60, 'other': true});
  });

  test('rejects invalid values without partially mutating the document', () {
    final document = <String, dynamic>{
      'maxSteps': 12,
      'timeoutSeconds': 60,
      'other': true,
    };

    expect(
      updateBlueprintRuntimeLimits(
        document,
        maxSteps: '51',
        timeoutSeconds: '90',
      ),
      isFalse,
    );
    expect(document, {
      'maxSteps': 12,
      'timeoutSeconds': 60,
      'other': true,
    });
  });
}
