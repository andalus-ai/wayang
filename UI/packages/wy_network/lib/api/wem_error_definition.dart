// GENERATED FILE. DO NOT EDIT; run python3 tools/wem/generate_catalogs.py.
/// Registry-backed WEM definitions generated from contracts/errors/registry.json.

class WemErrorDefinition {
  const WemErrorDefinition({
    required this.code,
    required this.category,
    required this.severity,
    required this.retryable,
    required this.defaultHttpStatus,
    required this.messageKey,
    required this.status,
    required this.owner,
  });

  final String code;
  final String category;
  final String severity;
  final bool retryable;
  final int defaultHttpStatus;
  final String messageKey;
  final String status;
  final String owner;
}

abstract final class WemErrorCatalog {
  static const Map<String, WemErrorDefinition> definitions = {
    "WYG-AUTH-001": WemErrorDefinition(
      code: "WYG-AUTH-001",
      category: "AUTHENTICATION",
      severity: "WARNING",
      retryable: false,
      defaultHttpStatus: 401,
      messageKey: "errors.legacy.unauthorized",
      status: "ACTIVE",
      owner: "Wayang API Core",
    ),
    "WYG-AUTH-002": WemErrorDefinition(
      code: "WYG-AUTH-002",
      category: "AUTHORIZATION",
      severity: "WARNING",
      retryable: false,
      defaultHttpStatus: 403,
      messageKey: "errors.legacy.forbidden",
      status: "ACTIVE",
      owner: "Wayang API Core",
    ),
    "WYG-CORE-001": WemErrorDefinition(
      code: "WYG-CORE-001",
      category: "NOT_FOUND",
      severity: "INFO",
      retryable: false,
      defaultHttpStatus: 404,
      messageKey: "errors.legacy.notFound",
      status: "ACTIVE",
      owner: "Wayang API Core",
    ),
    "WYG-CORE-002": WemErrorDefinition(
      code: "WYG-CORE-002",
      category: "CONFLICT",
      severity: "WARNING",
      retryable: false,
      defaultHttpStatus: 409,
      messageKey: "errors.legacy.conflict",
      status: "ACTIVE",
      owner: "Wayang API Core",
    ),
    "WYG-SYST-003": WemErrorDefinition(
      code: "WYG-SYST-003",
      category: "INFRASTRUCTURE",
      severity: "WARNING",
      retryable: true,
      defaultHttpStatus: 429,
      messageKey: "errors.legacy.tooManyRequests",
      status: "ACTIVE",
      owner: "Wayang API Core",
    ),
    "WYG-SYST-004": WemErrorDefinition(
      code: "WYG-SYST-004",
      category: "INFRASTRUCTURE",
      severity: "ERROR",
      retryable: true,
      defaultHttpStatus: 503,
      messageKey: "errors.legacy.unavailable",
      status: "ACTIVE",
      owner: "Wayang API Core",
    ),
    "WYG-SYST-005": WemErrorDefinition(
      code: "WYG-SYST-005",
      category: "INTERNAL",
      severity: "ERROR",
      retryable: false,
      defaultHttpStatus: 500,
      messageKey: "errors.legacy.internal",
      status: "ACTIVE",
      owner: "Wayang API Core",
    ),
    "WYG-VALD-001": WemErrorDefinition(
      code: "WYG-VALD-001",
      category: "VALIDATION",
      severity: "WARNING",
      retryable: false,
      defaultHttpStatus: 400,
      messageKey: "errors.legacy.badRequest",
      status: "ACTIVE",
      owner: "Wayang API Core",
    ),
    "WYG-VALD-002": WemErrorDefinition(
      code: "WYG-VALD-002",
      category: "VALIDATION",
      severity: "WARNING",
      retryable: false,
      defaultHttpStatus: 422,
      messageKey: "errors.legacy.validationFailed",
      status: "ACTIVE",
      owner: "Wayang API Core",
    ),
  };

  static WemErrorDefinition? find(String code) => definitions[code];
}
