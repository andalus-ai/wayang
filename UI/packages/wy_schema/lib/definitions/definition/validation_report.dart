import 'package:wy_core/utils/utils.dart';

import 'validation_item.dart';

class ValidationReport {
  const ValidationReport({required this.valid, required this.items});
  final bool valid;
  final List<ValidationItem> items;

  factory ValidationReport.fromJson(Map<String, dynamic> j) => ValidationReport(
        valid: j['valid'] == true,
        items: [
          for (final i in asList(j['items'])) ValidationItem.fromJson(asMap(i))
        ],
      );
}
