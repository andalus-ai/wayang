import '../services/release_helper.dart';

/// One parameter of a starter template, as `GET /api/v1/templates` describes it.
class TemplateParam {
  const TemplateParam(
      {required this.name,
      required this.description,
      required this.required,
      this.defaultValue});

  factory TemplateParam.fromJson(Map<String, dynamic> j) => TemplateParam(
        name: '${j['name'] ?? ''}',
        description: '${j['description'] ?? ''}',
        required: j['required'] == true,
        defaultValue: j['defaultValue'] as String?,
      );

  final String name;
  final String description;
  final bool required;
  final String? defaultValue;

  /// A switch (`true` / `false`) rather than free text.
  bool get isFlag => defaultValue == 'true' || defaultValue == 'false';

  /// What is wrong with [value], or null. Rules the Studio knows by name are reused; the server checks again.
  String? problem(String value) {
    if (value.trim().isEmpty) return required ? 'Required' : null;
    return assistantFieldProblem(name, value);
  }
}
