class ValidationItem {
  const ValidationItem(
      {required this.severity, required this.message, this.elementId});

  /// `ERROR` or `WARNING`.
  final String severity;
  final String message;
  final String? elementId;

  bool get isError => severity.toUpperCase() == 'ERROR';

  factory ValidationItem.fromJson(Map<String, dynamic> j) => ValidationItem(
        severity: (j['severity'] as String?) ?? 'ERROR',
        message: (j['message'] as String?) ?? '',
        elementId: j['elementId'] as String?,
      );
}
