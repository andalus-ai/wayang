import 'package:flutter/material.dart';
import 'package:wds/wds.dart';

/// Reports Studio API reachability from the requests the overview already made.
/// It deliberately says nothing about worker or executor health.
class DashboardConnection extends StatelessWidget {
  const DashboardConnection({super.key, required this.connected});

  final bool connected;

  @override
  Widget build(BuildContext context) => WdsSurface(
        padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 12),
        child: Row(
          children: [
            Icon(
              connected ? Icons.cloud_done_outlined : Icons.cloud_off_outlined,
              color: connected ? Theme.of(context).colorScheme.primary : Theme.of(context).colorScheme.outline,
            ),
            const SizedBox(width: 10),
            Expanded(
              child: Text(
                connected ? 'Workspace connected' : 'Workspace data unavailable',
                style: Theme.of(context).textTheme.bodyMedium,
              ),
            ),
            if (connected)
              const WdsBadge(label: 'API reachable', tone: WdsBadgeTone.success, dense: true),
          ],
        ),
      );
}
