import 'package:flutter_riverpod/legacy.dart';

/// Where the API lives. Build with `--dart-define=WAYANG_API=https://wayang.example.com` to preset it; the token
/// is entered in Settings and kept in memory only (reloading the page asks again).
const _defaultApi = String.fromEnvironment(
  'WAYANG_API',
  defaultValue: 'http://localhost:8080',
);

final apiConfigProvider = StateProvider<ApiConfig>(
  (ref) => const ApiConfig(baseUrl: _defaultApi),
);
