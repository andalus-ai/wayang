/// The nav key of the section currently shown: a [PlatformSection.key] or a plugin's id.
final selectedNavKeyProvider =
    StateProvider<String>((ref) => platformSectionDashboard.key);
