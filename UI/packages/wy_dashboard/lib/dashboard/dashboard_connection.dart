import 'package:material_ui/material_ui.dart';
import 'package:wds/wds.dart';

/// Reports Studio API reachability from definition requests. It deliberately
/// says nothing about worker or executor health.
class DashboardConnection extends StatelessWidget {
  const DashboardConnection({super.key, required this.connected});

  /// Null while requests are pending, false when all fail, true when one succeeds.
  final bool? connected;

  @override
  Widget build(BuildContext context) => WdsSurface(
        padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 12),
        child: Row(
          children: [
            Icon(
              connected == true
                  ? Icons.cloud_done_outlined
                  : connected == false
                      ? Icons.cloud_off_outlined
                      : Icons.cloud_sync_outlined,
              color: connected == true
                  ? Theme.of(context).colorScheme.primary
                  : Theme.of(context).colorScheme.outline,
            ),
            const SizedBox(width: 10),
            Expanded(
              child: Text(
                connected == true
                    ? 'Workspace connected'
                    : connected == false
                        ? 'Workspace unavailable'
                        : 'Checking workspace connection…',
                style: Theme.of(context).textTheme.bodyMedium,
              ),
            ),
            if (connected == true)
              const WdsBadge(
                label: 'API reachable',
                tone: WdsBadgeTone.success,
                dense: true,
              ),
          ],
        ),
      );
}
