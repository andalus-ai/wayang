import 'package:material_ui/material_ui.dart';
import 'package:flutter/widget_previews.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../features/workflow_pattern/state/pattern_library_provider.dart';
import '../features/workflow_pattern/widget/pattern_card.dart';

class TemplatesGalleryScreen extends ConsumerWidget {
  @Preview(name: "Pattern Card")
  const TemplatesGalleryScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final patternState = ref.watch(patternLibraryProvider);

    return Scaffold(
      appBar: AppBar(title: const Text('Workflow Templates')),
      body: GridView.builder(
        padding: const EdgeInsets.all(24),
        gridDelegate: const SliverGridDelegateWithFixedCrossAxisCount(
          crossAxisCount: 3,
          crossAxisSpacing: 24,
          mainAxisSpacing: 24,
          childAspectRatio: 1.2,
        ),
        itemCount: patternState.patterns.length,
        itemBuilder: (context, index) {
          final pattern = patternState.patterns[index];
          return PatternCard(pattern: pattern);
        },
      ),
    );
  }
}
