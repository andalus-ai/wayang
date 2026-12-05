import 'template_param.dart';

/// A starter template: what it is, which secrets it needs, and the parameters to ask for.
class TemplateInfo {
  const TemplateInfo({
    required this.id,
    required this.name,
    required this.description,
    required this.params,
    required this.secrets,
    this.category,
    this.modes = const [],
  });

  factory TemplateInfo.fromJson(Map<String, dynamic> j) => TemplateInfo(
        id: '${j['id'] ?? ''}',
        name: '${j['name'] ?? ''}',
        description: '${j['description'] ?? ''}',
        params: [
          for (final p
              in (j['params'] is List ? j['params'] as List : const []))
            if (p is Map) TemplateParam.fromJson(Map<String, dynamic>.from(p)),
        ],
        secrets: [
          for (final s
              in (j['secrets'] is List ? j['secrets'] as List : const []))
            '$s'
        ],
        category: j['category'] is String ? j['category'] as String : null,
        modes: [
          for (final m in (j['modes'] is List ? j['modes'] as List : const []))
            '$m'
        ],
      );

  final String id;
  final String name;
  final String description;
  final List<TemplateParam> params;
  final List<String> secrets;

  /// Optional grouping and mode names (`agent`, `process`, `integration`) a newer server may send; Studio guesses from the id when
  /// they are absent.
  final String? category;
  final List<String> modes;

  /// Per-parameter problems for [values] (parameter name to text); empty when the form can be sent.
  Map<String, String> problems(Map<String, String> values) => {
        for (final p in params)
          if (!p.isFlag &&
              p.problem(values[p.name] ?? p.defaultValue ?? '') != null)
            p.name: p.problem(values[p.name] ?? p.defaultValue ?? '')!,
      };

  /// The request parameters: values that differ from the default, plus every required one. Blank optional text is left out so the
  /// server's default applies.
  Map<String, String> request(Map<String, String> values) => {
        for (final p in params)
          if (p.required ||
              ((values[p.name] ?? '').trim().isNotEmpty &&
                  values[p.name]!.trim() != (p.defaultValue ?? '')))
            p.name: (values[p.name] ?? '').trim(),
      };
}
