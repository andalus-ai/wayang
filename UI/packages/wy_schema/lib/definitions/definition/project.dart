import 'package:wy_core/utils/utils.dart';

class Project {
  const Project(
      {required this.id,
      required this.name,
      this.description,
      this.createdAt,
      this.updatedAt});
  final String id;
  final String name;
  final String? description;
  final DateTime? createdAt;
  final DateTime? updatedAt;

  factory Project.fromJson(Map<String, dynamic> j) => Project(
        id: j['id'] as String,
        name: (j['name'] as String?) ?? (j['id'] as String),
        description: j['description'] as String?,
        createdAt: parseTime(j['createdAt']),
        updatedAt: parseTime(j['updatedAt']),
      );
}
