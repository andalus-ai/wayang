import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/theme.dart';
import '../studio/studio_modes.dart';
import '../../design_system/wds.dart';
import '../../providers/app_providers.dart';

/// Choose a mode: it filters the sections and, when [open] is true, goes to the mode's first section.
void chooseMode(WidgetRef ref, StudioMode mode, {bool open = true}) {
  ref.read(studioModeProvider.notifier).state = mode;
  final start = mode.startKey;
  if (open && start != null)
    ref.read(selectedNavKeyProvider.notifier).state = start;
}

/// The welcome for someone who has not chosen what they are building. Every card is a button; nothing is hidden for good, the
/// mode can be changed from the top bar at any time.
class ModeWelcome extends ConsumerWidget {
  const ModeWelcome({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    return WdsSurface(
      child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
        Text('What are you building?',
            style: Theme.of(context).textTheme.titleMedium),
        const SizedBox(height: 4),
        const Text(
          'Pick one to see just the tools for it. You can switch any time from the top bar; your work is not affected.',
          style: TextStyle(fontSize: 12, color: AppColors.textMutedDark),
        ),
        const SizedBox(height: 12),
        LayoutBuilder(builder: (context, c) {
          final columns = c.maxWidth >= 900
              ? 4
              : c.maxWidth >= 520
                  ? 2
                  : 1;
          const gap = 12.0;
          final width = (c.maxWidth - gap * (columns - 1)) / columns;
          return Wrap(spacing: gap, runSpacing: gap, children: [
            for (final m in [
              StudioMode.agent,
              StudioMode.process,
              StudioMode.integration,
              StudioMode.all
            ])
              SizedBox(
                  width: width,
                  child: ModeCard(mode: m, onTap: () => chooseMode(ref, m))),
          ]);
        }),
      ]),
    );
  }
}

/// One mode as a card: icon, name, what it is for.
class ModeCard extends StatelessWidget {
  const ModeCard(
      {super.key,
      required this.mode,
      required this.onTap,
      this.selected = false});

  final StudioMode mode;
  final VoidCallback onTap;
  final bool selected;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    return Semantics(
      button: true,
      selected: selected,
      label: '${mode.label}. ${mode.tagline}',
      child: InkWell(
        key: ValueKey('mode-card-${mode.name}'),
        borderRadius: BorderRadius.circular(12),
        onTap: onTap,
        child: Container(
          padding: const EdgeInsets.all(14),
          decoration: BoxDecoration(
            borderRadius: BorderRadius.circular(12),
            border: Border.all(
                color: selected ? scheme.primary : scheme.outlineVariant,
                width: selected ? 1.6 : 1),
          ),
          child:
              Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
            Icon(mode.icon, color: scheme.primary),
            const SizedBox(height: 8),
            Text(mode.label,
                style: const TextStyle(fontWeight: FontWeight.w700)),
            Text(mode.tagline,
                style: const TextStyle(
                    fontSize: 11.5, color: AppColors.textMutedDark)),
            const SizedBox(height: 6),
            Text(mode.description,
                style: const TextStyle(fontSize: 12),
                maxLines: 4,
                overflow: TextOverflow.ellipsis),
          ]),
        ),
      ),
    );
  }
}

/// The top-bar control that shows the current mode and switches it.
class ModeMenuButton extends ConsumerWidget {
  const ModeMenuButton({super.key, this.compact = false});

  final bool compact;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final chosen = ref.watch(studioModeProvider);
    final mode = chosen ?? StudioMode.all;
    return PopupMenuButton<StudioMode>(
      key: const ValueKey('mode-menu'),
      tooltip: 'Workspace mode: choose what you are building',
      initialValue: chosen,
      onSelected: (m) => chooseMode(ref, m, open: false),
      itemBuilder: (context) => [
        for (final m in StudioMode.values)
          PopupMenuItem(
            key: ValueKey('mode-${m.name}'),
            value: m,
            child: ListTile(
              dense: true,
              contentPadding: EdgeInsets.zero,
              leading: Icon(m.icon),
              title: Text(m.label),
              subtitle: Text(m.tagline),
              trailing:
                  m == mode ? const Icon(Icons.check_rounded, size: 18) : null,
            ),
          ),
      ],
      child: compact
          ? Padding(
              padding: const EdgeInsets.all(8),
              child: Icon(mode.icon,
                  size: 18, color: Theme.of(context).colorScheme.primary),
            )
          : WdsBadge(
              label: mode.label,
              tone: WdsBadgeTone.brand,
              dense: true,
              icon: mode.icon),
    );
  }
}
