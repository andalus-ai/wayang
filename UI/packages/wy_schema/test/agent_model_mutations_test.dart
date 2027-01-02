import 'package:flutter_test/flutter_test.dart';
import 'package:wy_definition/agent_blueprint/agent_model_mutations.dart';

void main() {
  test('updates only the legacy model string and preserves unknown fields', () {
    final document = <String, dynamic>{
      'id': 'support',
      'model': 'old-model-id',
      'modelHints': {'keep': true},
      'modelSelectionFuture': {'providerId': 'do-not-touch'},
      'tools': [
        {
          'type': 'http',
          'config': {'keep': true},
        },
      ],
    };

    expect(updateBlueprintLegacyModel(document, '  new-model-id  '), isTrue);
    expect(document, {
      'id': 'support',
      'model': 'new-model-id',
      'modelHints': {'keep': true},
      'modelSelectionFuture': {'providerId': 'do-not-touch'},
      'tools': [
        {
          'type': 'http',
          'config': {'keep': true},
        },
      ],
    });
  });

  test('clears only the legacy model string when the value is empty', () {
    final document = <String, dynamic>{
      'model': 'old-model-id',
      'other': 'preserve',
    };

    expect(updateBlueprintLegacyModel(document, '  '), isTrue);
    expect(document, {'other': 'preserve'});
  });

  test('does not overwrite malformed non-string legacy model values', () {
    final document = <String, dynamic>{
      'model': {'provider': 'unknown'},
    };

    expect(updateBlueprintLegacyModel(document, 'new-model-id'), isFalse);
    expect(document, {
      'model': {'provider': 'unknown'},
    });
  });
}
