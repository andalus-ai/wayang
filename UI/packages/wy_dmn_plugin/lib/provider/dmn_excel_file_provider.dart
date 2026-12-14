import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../dmn_excel_file.dart';

/// The host supplies platform-specific workbook selection and download.
final dmnExcelFilePortProvider = Provider<DmnExcelFilePort>(
  (ref) => throw StateError(
    'DmnExcelFilePort must be supplied by the host application.',
  ),
);
