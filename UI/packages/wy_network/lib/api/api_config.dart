/// Where the Wayang API lives and how to authenticate. The tenant is **not** configured here: the server takes it
/// from the verified token, never from the client.
class ApiConfig {
  const ApiConfig({required this.baseUrl, this.token, this.tenant});

  final String baseUrl;
  final String? token;

  /// Sent as `X-Tenant` (Numu mode): the tenant to act in. The server checks membership; it is a request, not a claim.
  final String? tenant;

  bool get isConfigured => baseUrl.trim().isNotEmpty;

  ApiConfig copyWith({
    String? baseUrl,
    String? token,
    bool clearToken = false,
    String? tenant,
  }) => ApiConfig(
    baseUrl: baseUrl ?? this.baseUrl,
    token: clearToken ? null : (token ?? this.token),
    tenant: tenant ?? this.tenant,
  );
}
