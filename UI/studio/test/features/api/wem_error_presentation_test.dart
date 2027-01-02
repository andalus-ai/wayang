import 'package:flutter_test/flutter_test.dart';
import 'package:wy_network/api/api_client.dart';
import 'package:wy_network/api/wem_error_presentation.dart';
import 'package:wy_network/api/wem_api_error.dart';

void main() {
  group('WemErrorPresentation', () {
    test(
        'resolves top-level and field message keys through the locale callback',
        () {
      final error = WayangApiException.withWemError(
        422,
        'WYG-VALD-002',
        'Validation failed',
        details: const [],
        wemError: WemApiError.fromMap({
          'code': 'WYG-VALD-002',
          'severity': 'WARNING',
          'retryable': false,
          'messageKey': 'errors.legacy.validationFailed',
          'traceId': 'trace-123',
          'correlationId': 'corr-456',
          'fieldErrors': [
            {
              'field': 'nodes[0].name',
              'code': 'WYG-VALD-002',
              'messageKey': 'errors.node.name.required',
            },
          ],
        }),
      );

      final presentation = WemErrorPresentation.fromException(
        error,
        resolveMessage: (key) => switch (key) {
          'errors.legacy.validationFailed' => 'Please correct the workflow.',
          'errors.node.name.required' => 'Enter a node name.',
          _ => null,
        },
      );

      expect(presentation.message, 'Please correct the workflow.');
      expect(presentation.severity, 'WARNING');
      expect(presentation.retryable, isFalse);
      expect(presentation.fieldErrors.single.field, 'nodes[0].name');
      expect(presentation.fieldErrors.single.message, 'Enter a node name.');
      expect(presentation.traceReference, 'trace-123');
      expect(presentation.correlationId, 'corr-456');
    });

    test(
        'preserves legacy message and details when no translation is available',
        () {
      const error = WayangApiException(
        422,
        'VALIDATION_FAILED',
        'Invalid workflow',
        ['Node name is required'],
      );

      final presentation = WemErrorPresentation.fromException(error);

      expect(presentation.message, 'Invalid workflow');
      expect(presentation.details, ['Node name is required']);
      expect(presentation.displayMessage,
          'Invalid workflow\nNode name is required');
      expect(presentation.fieldErrors, isEmpty);
    });

    test('does not display untranslated keys as field messages', () {
      final error = WayangApiException.withWemError(
        422,
        'WYG-VALD-002',
        'Validation failed',
        details: const [],
        wemError: WemApiError.fromMap({
          'code': 'WYG-VALD-002',
          'fieldErrors': [
            {'field': 'name', 'messageKey': 'errors.unknown'},
          ],
        }),
      );

      final presentation = WemErrorPresentation.fromException(
        error,
        resolveMessage: (_) => null,
      );

      expect(presentation.fieldErrors.single.message, 'This field is invalid.');
      expect(
          presentation.fieldErrors.single.message, isNot(contains('errors.')));
    });

    test('matches only explicit field aliases and ignores nested fields', () {
      final error = WayangApiException.withWemError(
        422,
        'WYG-VALD-002',
        'Validation failed',
        details: const [],
        wemError: WemApiError.fromMap({
          'code': 'WYG-VALD-002',
          'fieldErrors': [
            {'field': 'owner.name', 'messageKey': 'errors.owner.name'},
            {'field': '/name', 'messageKey': 'errors.project.name'},
            {'field': 'unknown', 'messageKey': 'errors.unknown'},
          ],
        }),
      );
      final presentation = WemErrorPresentation.fromException(
        error,
        resolveMessage: (key) => switch (key) {
          'errors.owner.name' => 'Owner name is required.',
          'errors.project.name' => 'Project name is required.',
          'errors.unknown' => 'Unknown field.',
          _ => null,
        },
      );

      expect(presentation.messageForField(const ['name', 'project.name']),
          'Project name is required.');
      expect(presentation.messageForField(const ['description']), isNull);
      expect(presentation.messageForField(const ['owner.name']),
          'Owner name is required.');
    });

    test('supports separate configuration key and value aliases', () {
      final error = WayangApiException.withWemError(
        422,
        'WYG-VALD-002',
        'Configuration is invalid',
        details: const [],
        wemError: WemApiError.fromMap({
          'code': 'WYG-VALD-002',
          'fieldErrors': [
            {'field': 'config.key', 'messageKey': 'errors.config.key'},
            {'field': 'value', 'messageKey': 'errors.config.value'},
          ],
        }),
      );
      final presentation = WemErrorPresentation.fromException(
        error,
        resolveMessage: (key) => switch (key) {
          'errors.config.key' => 'Use a valid setting name.',
          'errors.config.value' => 'Enter a setting value.',
          _ => null,
        },
      );

      expect(presentation.messageForField(const ['key', 'name', 'config.key']),
          'Use a valid setting name.');
      expect(presentation.messageForField(const ['value', 'config.value']),
          'Enter a setting value.');
    });

    test('retains unmatched field messages for form-level feedback', () {
      final error = WayangApiException.withWemError(
        422,
        'WYG-VALD-002',
        'Validation failed',
        details: const [],
        wemError: WemApiError.fromMap({
          'code': 'WYG-VALD-002',
          'fieldErrors': [
            {'field': 'name', 'messageKey': 'errors.name'},
            {'field': 'owner.email', 'messageKey': 'errors.owner.email'},
          ],
        }),
      );
      final presentation = WemErrorPresentation.fromException(
        error,
        resolveMessage: (key) => switch (key) {
          'errors.name' => 'Name is required.',
          'errors.owner.email' => 'Owner email is invalid.',
          _ => null,
        },
      );

      expect(presentation.unmatchedFieldMessages(const ['name']),
          ['Owner email is invalid.']);
    });

    test('uses a generic message when the legacy message is empty', () {
      const error = WayangApiException(500, 'INTERNAL', '');
      final presentation = WemErrorPresentation.fromException(error);
      expect(presentation.message, 'Request failed');
    });
  });
}
