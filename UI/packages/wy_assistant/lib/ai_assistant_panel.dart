import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import 'ai_workflow_suggestion.dart';
import 'assistant_chat_view.dart';
import 'assistant_header.dart';
import 'assistant_tools_view.dart';

class AIAssistantPanel extends ConsumerStatefulWidget {
  const AIAssistantPanel({super.key});

  @override
  ConsumerState<AIAssistantPanel> createState() => _AIAssistantPanelState();
}

class _AIAssistantPanelState extends ConsumerState<AIAssistantPanel>
    with SingleTickerProviderStateMixin {
  late TabController _tabController;
  final _assistant = AIWorkflowAssistant(apiKey: 'wayang-internal-key');

  @override
  void initState() {
    super.initState();
    _tabController = TabController(length: 2, vsync: this);
  }

  @override
  void dispose() {
    _tabController.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return Container(
      width: 400,
      decoration: BoxDecoration(
        color: const Color(0xFFFDFBF7), // Creamy white
        border: Border(left: BorderSide(color: Colors.brown.shade100)),
      ),
      child: Column(
        children: [
          // Modular Header
          const AssistantHeader(),

          // Balanced TabBar
          Container(
            color: const Color(0xFF3E2723), // BatikColors.leather
            child: TabBar(
              controller: _tabController,
              indicatorColor: const Color(0xFFD4AF37), // BatikColors.gold
              indicatorWeight: 3,
              labelColor: Colors.white,
              unselectedLabelColor: Colors.white70,
              labelStyle: const TextStyle(
                fontWeight: FontWeight.bold,
                fontSize: 13,
              ),
              tabs: const [
                Tab(text: 'CHAT'),
                Tab(text: 'DESIGN TOOLS'),
              ],
            ),
          ),

          // Content
          Expanded(
            child: TabBarView(
              controller: _tabController,
              children: [
                const AssistantChatView(),
                AssistantToolsView(assistant: _assistant),
              ],
            ),
          ),
        ],
      ),
    );
  }
}
