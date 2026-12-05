import 'package:flutter_riverpod/flutter_riverpod.dart';

import 'api_config_provider.dart';

/// The single seam between the UI and the server.
final repositoryProvider = Provider<WayangRepository>((ref) {
  return WayangRepository(ApiClient(ref.watch(apiConfigProvider)));
});
