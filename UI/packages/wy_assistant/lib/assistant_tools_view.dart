import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../collaboration/model/node_suggestion.dart';
import '../collaboration/model/workflow_optimization.dart';
import '../collaboration/state/workflow_provider.dart';
import 'ai_workflow_suggestion.dart';

class AssistantToolsView extends ConsumerStatefulWidget {
  final AIWorkflowAssistant assistant;
  const AssistantToolsView({super.key, required this.assistant});

  @override
  ConsumerState<AssistantToolsView> createState() => _AssistantToolsViewState();
}

class _AssistantToolsViewState extends ConsumerState<AssistantToolsView> {
  final _promptController = TextEditingController();
  bool _isGenerating = false;
  List<NodeSuggestion>? _suggestions;
  List<WorkflowOptimization>? _optimizations;
  List<String>? _projectSuggestions;

  @override
  void dispose() {
    _promptController.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return ListView(
      padding: const EdgeInsets.all(16),
      children: [
        // Generate from description
        _buildToolCard(
          icon: Icons.auto_awesome,
          title: 'Generate Workflow',
          child: Column(
            children: [
              TextField(
                controller: _promptController,
                decoration: InputDecoration(
                  hintText: 'Describe your workflow intent...',
                  border: OutlineInputBorder(
                    borderRadius: BorderRadius.circular(8),
                  ),
                  enabledBorder: OutlineInputBorder(
                    borderRadius: BorderRadius.circular(8),
                    borderSide: BorderSide(color: Colors.brown.shade100),
                  ),
                ),
                maxLines: 3,
              ),
              const SizedBox(height: 12),
              SizedBox(
                width: double.infinity,
                child: ElevatedButton(
                  onPressed: _isGenerating ? null : _generateWorkflow,
                  style: ElevatedButton.styleFrom(
                    backgroundColor: const Color(
                      0xFF3E2723,
                    ), // BatikColors.leather
                    foregroundColor: const Color(
                      0xFFF4EBD0,
                    ), // BatikColors.parchment
                    shape: RoundedRectangleBorder(
                      borderRadius: BorderRadius.circular(8),
                    ),
                  ),
                  child: _isGenerating
                      ? const SizedBox(
                          width: 20,
                          height: 20,
                          child: CircularProgressIndicator(
                            strokeWidth: 2,
                            color: Colors.white,
                          ),
                        )
                      : const Text('Generate From Intent'),
                ),
              ),
            ],
          ),
        ),

        const SizedBox(height: 16),

        // Design Suggestions
        if (_projectSuggestions != null && _projectSuggestions!.isNotEmpty) ...[
          _buildSectionHeader('Design Advice'),
          ..._projectSuggestions!.map((advice) => _buildAdviceCard(advice)),
          const SizedBox(height: 16),
        ],

        // Suggestions
        if (_suggestions != null) ...[
          _buildSectionHeader('Suggested Next Nodes'),
          ..._suggestions!.map(
            (suggestion) => _buildSuggestionCard(suggestion),
          ),
          const SizedBox(height: 16),
        ],

        // Optimizations
        if (_optimizations != null) ...[
          _buildSectionHeader('Optimization Suggestions'),
          ..._optimizations!.map((opt) => _buildOptimizationCard(opt)),
          const SizedBox(height: 16),
        ],

        // Actions
        Row(
          children: [
            Expanded(
              child: OutlinedButton.icon(
                onPressed: _analyzeWorkflow,
                icon: const Icon(Icons.analytics),
                label: const Text('Analyze'),
                style: OutlinedButton.styleFrom(
                  foregroundColor: const Color(0xFF5D4037),
                ),
              ),
            ),
            const SizedBox(width: 8),
            Expanded(
              child: OutlinedButton.icon(
                onPressed: _getSuggestions,
                icon: const Icon(Icons.tips_and_updates),
                label: const Text('Suggest'),
                style: OutlinedButton.styleFrom(
                  foregroundColor: const Color(0xFF5D4037),
                ),
              ),
            ),
          ],
        ),
      ],
    );
  }

  Widget _buildToolCard({
    required IconData icon,
    required String title,
    required Widget child,
  }) {
    return Card(
      elevation: 0,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(12),
        side: BorderSide(color: Colors.brown.shade50),
      ),
      color: Colors.white,
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              children: [
                Icon(icon, color: const Color(0xFFCC7722)), // BatikColors.ochre
                const SizedBox(width: 8),
                Text(
                  title,
                  style: const TextStyle(
                    fontWeight: FontWeight.bold,
                    fontSize: 16,
                  ),
                ),
              ],
            ),
            const SizedBox(height: 12),
            child,
          ],
        ),
      ),
    );
  }

  Widget _buildSectionHeader(String title) {
    return Padding(
      padding: const EdgeInsets.only(bottom: 8),
      child: Text(
        title,
        style: const TextStyle(
          fontWeight: FontWeight.bold,
          fontSize: 14,
          color: Color(0xFF5D4037),
        ),
      ),
    );
  }

  Widget _buildAdviceCard(String advice) {
    return Card(
      elevation: 0,
      color: const Color(0xFFFFF8E1), // Light amber
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(12),
        side: const BorderSide(color: Color(0xFFFFECB3)),
      ),
      child: ListTile(
        leading: const Icon(Icons.tips_and_updates, color: Color(0xFFFFA000)),
        title: Text(advice, style: const TextStyle(fontSize: 13)),
      ),
    );
  }

  Widget _buildSuggestionCard(NodeSuggestion suggestion) {
    return Card(
      elevation: 0,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(12),
        side: BorderSide(color: Colors.brown.shade50),
      ),
      child: ListTile(
        leading: Icon(suggestion.type.icon, color: suggestion.type.color),
        title: Text(suggestion.type.displayName),
        subtitle: Text(suggestion.reason, style: const TextStyle(fontSize: 12)),
        trailing: Text(
          '${(suggestion.confidence * 100).toInt()}%',
          style: const TextStyle(
            fontWeight: FontWeight.bold,
            color: Colors.green,
          ),
        ),
        onTap: () => _applySuggestion(suggestion),
      ),
    );
  }

  Widget _buildOptimizationCard(WorkflowOptimization opt) {
    return Card(
      elevation: 0,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(12),
        side: BorderSide(color: Colors.brown.shade50),
      ),
      child: ListTile(
        leading: Icon(
          Icons.lightbulb,
          color: opt.impact == 'high' ? Colors.orange : Colors.blue,
        ),
        title: Text(opt.title),
        subtitle: Text(opt.description, style: const TextStyle(fontSize: 12)),
      ),
    );
  }

  // Logic methods (moved from AIAssistantPanel)
  Future<void> _generateWorkflow() async {
    if (_promptController.text.trim().isEmpty) return;
    setState(() => _isGenerating = true);
    try {
      final workflow = await widget.assistant.generateWorkflowFromDescription(
        _promptController.text.trim(),
      );
      if (!mounted) return;
      ref.read(workflowProvider.notifier).loadWorkflow(workflow);
      ScaffoldMessenger.of(context)
          .showSnackBar(const SnackBar(content: Text('Workflow generated!')));
    } catch (e) {
      if (!mounted) return;
      ScaffoldMessenger.of(context)
          .showSnackBar(SnackBar(content: Text('Error: $e')));
    } finally {
      if (mounted) setState(() => _isGenerating = false);
    }
  }

  Future<void> _getSuggestions() async {
    final workflowState = ref.read(workflowProvider);
    if (workflowState.currentWorkflow == null) return;

    if (workflowState.selectedNodes.isNotEmpty) {
      final suggestions = await widget.assistant.suggestNextNode(
        workflowState.currentWorkflow!,
        workflowState.selectedNodes.first,
      );
      if (mounted) setState(() => _suggestions = suggestions);
    }

    final projectSuggestions = await widget.assistant.getProjectSuggestions(
      workflowState.currentWorkflow!,
    );
    if (mounted) setState(() => _projectSuggestions = projectSuggestions);
  }

  Future<void> _analyzeWorkflow() async {
    final workflowState = ref.read(workflowProvider);
    if (workflowState.currentWorkflow == null) return;

    final optimizations = await widget.assistant.analyzeWorkflow(
      workflowState.currentWorkflow!,
    );
    if (mounted) setState(() => _optimizations = optimizations);
  }

  void _applySuggestion(NodeSuggestion suggestion) {
    final workflowState = ref.read(workflowProvider);
    if (workflowState.selectedNodes.isEmpty) return;
    final currentNode = workflowState.selectedNodes.first;
    ref
        .read(workflowProvider.notifier)
        .addNode(
          suggestion.type,
          Offset(currentNode.position.x + 250, currentNode.position.y),
        );
  }
}
