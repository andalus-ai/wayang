/// Public API for Wayang's HTTP/API client layer.
///
/// Contains transport, error modeling, and API configuration only.
/// Feature providers and Studio state live in `wy_studio_core`.
library;

export 'api/api_binary_respond.dart';
export 'api/api_client.dart';
export 'api/api_config.dart';
export 'api/wayang_api_exception.dart';
export 'api/wem_api_error.dart';
export 'api/wem_error_definition.dart';
export 'api/wem_error_presentation.dart';
