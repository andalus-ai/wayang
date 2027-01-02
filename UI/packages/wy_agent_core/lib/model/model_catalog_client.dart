import 'package:wy_network/api/api_client.dart';

import 'model_catalog_page.dart';

export 'model_catalog_page.dart';

/// Typed, read-only client for the Andalus application model catalog.
///
/// This client deliberately does not mutate agent definitions or infer a
/// provider from the legacy `model` string. Persisted selection semantics
/// remain owned by the separately versioned agent invocation contract.
class ModelCatalogClient {
  const ModelCatalogClient(this._api);

  final ApiClient _api;

  Future<ModelCatalogPage> list({
    String? providerId,
    String? capability,
    int offset = 0,
    int limit = 100,
  }) async {
    if (offset < 0) {
      throw ArgumentError.value(offset, 'offset', 'must not be negative');
    }
    if (limit < 1 || limit > 200) {
      throw ArgumentError.value(limit, 'limit', 'must be between 1 and 200');
    }

    final json = await _api.getJson(
      '/api/v1/models',
      query: {
        'providerId': providerId,
        'capability': capability,
        'offset': '$offset',
        'limit': '$limit',
      },
    );
    if (json is! Map) {
      throw const FormatException(
        'Model catalog response must be a JSON object',
      );
    }
    return ModelCatalogPage.fromJson(Map<String, dynamic>.from(json));
  }
}
