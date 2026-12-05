import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_riverpod/legacy.dart';

import '../../../../../packages/wy_core/lib/repository/repository_provider.dart';
import '../models/config_item.dart';

/// The scope being edited: null is the whole tenant, otherwise a project id.
final configScopeProvider = StateProvider.autoDispose<String?>((ref) => null);

/// The text typed in the settings search box.
final configSearchProvider = StateProvider.autoDispose<String>((ref) => '');

/// Settings whose name or value contains every word of [query] (case-insensitive).
List<ConfigItem> filterConfig(List<ConfigItem> all, String query) {
  final words = query
      .toLowerCase()
      .split(RegExp(r'\s+'))
      .where((w) => w.isNotEmpty)
      .toList();
  if (words.isEmpty) return all;
  return all
      .where((c) => words.every('${c.key} ${c.value}'.toLowerCase().contains))
      .toList();
}

final configProvider = FutureProvider.autoDispose<List<ConfigItem>>((ref) {
  final scope = ref.watch(configScopeProvider);
  return ref.watch(repositoryProvider).listConfig(project: scope);
});
