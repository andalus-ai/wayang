import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import 'package:wy_studio_core/studio/studio_modes.dart';
import 'package:wy_studio_core/studio/studio_provider.dart';
import 'package:wy_studio_core/providers/navigation_provider.dart';

/// Compact mode switcher shared by the Studio shell's top bar.
class ModeMenuButton extends ConsumerWidget {
  const ModeMenuButton({super.key, this.compact = false});

  final bool compact;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final mode = ref.watch(effectiveModeProvider);
    return PopupMenuButton<StudioMode>(
      tooltip: 'Change workspace mode',
      initialValue: mode,
      onSelected: (next) {
        ref.read(studioModeProvider.notifier).state = next;
        final startKey = next.startKey;
        if (startKey != null) {
          ref.read(selectedNavKeyProvider.notifier).state = startKey;
        }
      },
      itemBuilder: (context) => [
        for (final option in StudioMode.values)
          PopupMenuItem<StudioMode>(
            value: option,
            child: Row(
              children: [
                Icon(option.icon, size: 18),
                const SizedBox(width: 10),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      Text(option.label),
                      Text(
                        option.tagline,
                        style: Theme.of(context).textTheme.bodySmall,
                      ),
                    ],
                  ),
                ),
                if (option == mode) const Icon(Icons.check_rounded, size: 16),
              ],
            ),
          ),
      ],
      child: compact
          ? Icon(Icons.tune_rounded,
              semanticLabel: 'Workspace mode: ${mode.label}')
          : Row(
              mainAxisSize: MainAxisSize.min,
              children: [
                Icon(mode.icon, size: 18),
                const SizedBox(width: 8),
                Text(mode.label),
                const Icon(Icons.arrow_drop_down_rounded),
              ],
            ),
    );
  }
}
