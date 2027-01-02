import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import 'assistant_chat_state.dart';

class AssistantFloatingButton extends ConsumerWidget {
  const AssistantFloatingButton({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final isVisible = ref.watch(assistantPanelVisibilityProvider);

    return FloatingActionButton(
      onPressed: () {
        ref.read(assistantPanelVisibilityProvider.notifier).state = !isVisible;
      },
      backgroundColor: Colors.transparent,
      elevation: 0,
      child: Container(
        width: 56,
        height: 56,
        decoration: BoxDecoration(
          shape: BoxShape.circle,
          gradient: LinearGradient(
            begin: Alignment.topLeft,
            end: Alignment.bottomRight,
            colors: [
              const Color(0xFF8D6E63), // Leather Brown
              const Color(0xFF5D4037), // Deep Brown
            ],
          ),
          boxShadow: [
            BoxShadow(
              color: Colors.black.withOpacity(0.3),
              blurRadius: 8,
              offset: const Offset(0, 4),
            ),
          ],
          border: Border.all(
            color: const Color(0xFFFFD54F).withOpacity(0.5), // Gold highlight
            width: 1.5,
          ),
        ),
        child: Icon(
          isVisible ? Icons.close : Icons.assistant,
          color: const Color(0xFFF5F5DC), // Parchment
        ),
      ),
    );
  }
}
