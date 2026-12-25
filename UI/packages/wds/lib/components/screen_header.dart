import 'package:material_ui/material_ui.dart';
import 'package:wy_core/theme/theme.dart';

import 'section_header.dart';

/// Header row used at the top of every feature screen: title, subtitle and
/// a slot for trailing actions.
class ScreenHeader extends StatelessWidget {
  const ScreenHeader({
    super.key,
    required this.title,
    this.subtitle,
    this.actions = const [],
    this.icon,
  });

  final String title;
  final String? subtitle;
  final List<Widget> actions;
  final IconData? icon;

  @override
  Widget build(BuildContext context) {
    final header = WdsSectionHeader(
      title: title,
      description: subtitle,
      actions: actions,
    );
    if (icon == null) return header;
    return Row(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Container(
          padding: const EdgeInsets.all(10),
          decoration: BoxDecoration(
            gradient: const LinearGradient(colors: AppColors.brandGradient),
            borderRadius: BorderRadius.circular(AppRadius.md),
          ),
          child: Icon(icon, color: Colors.white, size: 20),
        ),
        const SizedBox(width: 14),
        Expanded(child: header),
      ],
    );
  }
}
