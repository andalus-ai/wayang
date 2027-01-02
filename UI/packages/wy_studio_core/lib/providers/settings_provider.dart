import 'package:flutter_riverpod/legacy.dart';
import 'package:material_ui/material_ui.dart';

/// Light is the default workspace appearance; users can switch to dark mode.
final themeModeProvider = StateProvider<ThemeMode>((ref) => ThemeMode.light);
