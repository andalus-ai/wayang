import 'package:flutter_test/flutter_test.dart';
import 'package:wayang_studio/features/release/services/release_helper.dart';

void main() {
  group('configProblem', () {
    test('accepts ordinary settings and multiline values', () {
      expect(configProblem('API_BASE_URL', 'https://api.example.test'), isNull);
      expect(configProblem('PROMPT', 'first line\nsecond line'), isNull);
    });

    test('rejects credential-like names and unresolved references', () {
      expect(configProblem('API_TOKEN', 'value'), isNotNull);
      expect(configProblem('BASE_URL', r'${config:HOST}'), isNotNull);
    });

    test('rejects control characters and oversized values', () {
      expect(configProblem('BASE_URL', 'bad\u0001value'), isNotNull);
      expect(configProblem('BASE_URL', 'x' * 4097), isNotNull);
    });
  });

  group('releaseFieldProblem', () {
    test('validates Maven coordinates and Java package names', () {
      expect(releaseFieldProblem('groupId', 'com.example'), isNull);
      expect(releaseFieldProblem('artifactId', 'agent-api'), isNull);
      expect(releaseFieldProblem('version', '1.2.3-SNAPSHOT'), isNull);
      expect(releaseFieldProblem('package', 'com.example.release'), isNull);
      expect(releaseFieldProblem('package', 'com.example.class'), contains('keyword'));
    });
  });

  group('assistantFieldProblem', () {
    test('validates assistant template inputs', () {
      expect(assistantFieldProblem('chatId', '-12345'), isNull);
      expect(assistantFieldProblem('model', 'openai/gpt-4o-mini'), isNull);
      expect(assistantFieldProblem('timezone', 'Asia/Jakarta'), isNull);
      expect(assistantFieldProblem('chatId', 'not-a-number'), isNotNull);
    });
  });
}
