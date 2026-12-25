import 'package:flutter_riverpod/legacy.dart';

import '../features/studio/platform.dart';

/// The nav key of the section currently shown: a [PlatformSection.key] or a plugin's id.
final selectedNavKeyProvider =
    StateProvider<String>((ref) => platformSectionDashboard.key);
