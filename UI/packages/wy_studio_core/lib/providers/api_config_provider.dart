import 'package:flutter_riverpod/legacy.dart';

import 'package:wy_network/api/api_config.dart';

/// Default endpoint for this Studio application instance.
///
/// Connection credentials are intentionally kept in memory only. API
/// configuration belongs to the application host, not the shared UI
/// foundation package.
const _defaultApi = String.fromEnvironment(
  'WAYANG_API',
  defaultValue: 'http://localhost:8080',
);

final apiConfigProvider = StateProvider<ApiConfig>(
  (ref) => const ApiConfig(baseUrl: _defaultApi),
);
