import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:wds/wds.dart';

import 'package:wy_studio_core/providers/navigation_provider.dart';
import 'package:wy_studio_core/studio/studio_modes.dart';

class DashboardHero extends ConsumerWidget {
  const DashboardHero({super.key, required this.mode, required this.executes});

  final StudioMode mode;
  final AsyncValue<bool> executes;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final target = mode.startKey ?? 'projects';
    return WdsSurface(
      padding: const EdgeInsets.all(22),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(mode.label, style: Theme.of(context).textTheme.labelLarge),
          const SizedBox(height: 8),
          Text(
            'Build, connect and automate in one workspace.',
            style: Theme.of(context).textTheme.headlineSmall,
          ),
          const SizedBox(height: 8),
          Text(mode.description, style: Theme.of(context).textTheme.bodyMedium),
          const SizedBox(height: 16),
          Wrap(
            spacing: 8,
            runSpacing: 8,
            children: [
              WdsButton(
                label: mode.startKey == null
                    ? 'Explore projects'
                    : 'Start building',
                icon: Icons.arrow_forward_rounded,
                onPressed: () =>
                    ref.read(selectedNavKeyProvider.notifier).state = target,
              ),
              WdsButton(
                label: 'Workspace',
                variant: WdsButtonVariant.secondary,
                icon: Icons.inventory_2_outlined,
                onPressed: () =>
                    ref.read(selectedNavKeyProvider.notifier).state =
                        'workspace',
              ),
              if (executes.maybeWhen(
                data: (value) => value,
                orElse: () => false,
              ))
                const WdsBadge(
                  label: 'Execution enabled',
                  tone: WdsBadgeTone.success,
                ),
            ],
          ),
        ],
      ),
    );
  }
}
