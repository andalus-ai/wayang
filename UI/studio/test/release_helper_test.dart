import 'package:flutter_test/flutter_test.dart';
import 'package:wayang_studio/features/release/services/release_helper.dart';

void main() {
  group('configProblem', () {
    test('accepts ordinary settings and rejects credential-like names', () {
      expect(configProblem('BASE_URL', 'https://example.test'), isNull);
      expect(configProblem('API_TOKEN', 'value'), contains('secret'));
    });

    test('rejects invalid names, oversized values and control characters', () {
      expect(configProblem('bad name', 'value'), isNotNull);
      expect(configProblem('NAME', 'x' * 4097), isNotNull);
      expect(configProblem('NAME', 'a\u0001b'), isNotNull);
    });

    test('rejects nested config references in values', () {
      expect(configProblem('NAME', r'${OTHER}'), isNotNull);
    });
  });

  group('releaseFieldProblem', () {
    test('validates coordinates and rejects Java keywords in package segments', () {
      expect(releaseFieldProblem('groupId', 'com.example'), isNull);
      expect(releaseFieldProblem('package', 'com.example.agent'), isNull);
      expect(releaseFieldProblem('package', 'com.class.agent'), contains('keyword'));
      expect(releaseFieldProblem('artifactId', 'my-agent'), isNull);
      expect(releaseFieldProblem('version', '1.2.0-SNAPSHOT'), isNull);
    });
  });

  group('assistantFieldProblem', () {
    test('validates representative template fields', () {
      expect(assistantFieldProblem('chatId', '-12345'), isNull);
      expect(assistantFieldProblem('chatId', 'not-a-number'), isNotNull);
      expect(assistantFieldProblem('memoryTurns', '30'), isNull);
      expect(assistantFieldProblem('memoryTurns', '31'), isNotNull);
      expect(assistantFieldProblem('topic', ''), isNotNull);
    });
  });
}
