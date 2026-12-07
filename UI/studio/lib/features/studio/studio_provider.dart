import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_riverpod/legacy.dart';
import 'package:wy_core/wy_core.dart';

import 'studio_helper.dart';
import 'studio_modes.dart';

/// What the person is building (see [StudioMode]); null until they choose, which shows the welcome and every section. Remembered in
/// this browser only (the mode name under `wayang.mode`, written by the shell); nothing is stored on the server.
final studioModeProvider = StateProvider<StudioMode?>(
    (ref) => studioModeFromName(readPreference(studioModePreferenceKey)));

const studioModePreferenceKey = 'mode';

/// The mode that decides which sections show: the choice, or everything before one is made.
final effectiveModeProvider = Provider<StudioMode>(
    (ref) => ref.watch(studioModeProvider) ?? StudioMode.all);
