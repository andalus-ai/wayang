import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../dmn_file_exchange.dart';

/// The host supplies platform-specific XLSX selection and save operations.
final dmnFileExchangePortProvider = Provider<DmnFileExchangePort>(
  (ref) => throw StateError(
    'DmnFileExchangePort must be supplied by the host application.',
  ),
);
