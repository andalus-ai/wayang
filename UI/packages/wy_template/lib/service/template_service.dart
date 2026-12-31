// services/template_service.dart
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../../models/execution_log_entry.dart';
import '../../../models/template.dart';
import '../../../utils/log_provider.dart';
import 'template_engine.dart';

class TemplateService {
  final Ref _ref;
  final TemplateEngine _engine = TemplateEngine(templateDirectory: 'templates');

  TemplateService(this._ref);

  Future<void> executeTemplate(Template template) async {
    try {
      // Your template execution logic here
      final result = _engine.render(template.name, template.defaultContext);

      // Log the execution
      final logEntry = ExecutionLogEntry(
        id: 'exec_${DateTime.now().millisecondsSinceEpoch}',
        templateId: template.id,
        templateName: template.name,
        action: 'Template Execution',
        nodeName: 'Template Engine',
        timestamp: DateTime.now(),
        processingTime: Duration.zero, // Calculate actual time
        status: ExecutionStatus.success,
        outputSize: result.length,
      );

      // Add to log system
      _ref.read(logProvider.notifier).info(
            '[${logEntry.action}] ${logEntry.templateName} - ${logEntry.status}',
          );
    } catch (e) {
      // Handle error
      final errorEntry = ExecutionLogEntry(
        id: 'exec_${DateTime.now().millisecondsSinceEpoch}',
        templateId: template.id,
        templateName: template.name,
        action: 'Template Execution Failed',
        nodeName: 'Template Engine',
        timestamp: DateTime.now(),
        status: ExecutionStatus.error,
        errorMessage: e.toString(),
      );

      // Add to log system
      _ref.read(logProvider.notifier).error(
            '[${errorEntry.action}] ${errorEntry.templateName}',
            e,
          );
    }
  }
}
