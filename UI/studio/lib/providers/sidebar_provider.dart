import 'package:flutter_riverpod/legacy.dart';
import 'package:wy_core/core/preferences.dart';

/// Whether the desktop navigation rail shows labels. Persisted as a non-sensitive browser preference.
const sidebarExpandedPreferenceKey = 'sidebar.expanded';
final sidebarExpandedProvider = StateProvider<bool>(
    (ref) => readPreference(sidebarExpandedPreferenceKey) != 'false');
