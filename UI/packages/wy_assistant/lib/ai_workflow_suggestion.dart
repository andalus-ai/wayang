import 'package:dio/dio.dart';
import 'package:wy_core_schema/schema/model/model_factory.dart';
import 'package:wy_core_schema/schema/node/node_type.dart';
import 'package:wy_core_schema/schema/workflow/workflow.dart';
import 'package:wy_core_schema/schema/workflow/workflow_node.dart';

import '../collaboration/model/node_suggestion.dart';
import '../collaboration/model/workflow_optimization.dart';

class AIWorkflowAssistant {
  final String apiKey;
  final Dio _dio = Dio(BaseOptions(baseUrl: 'http://localhost:31713'));

  AIWorkflowAssistant({required this.apiKey});

  // Fetch contextual suggestions from backend
  Future<List<String>> getProjectSuggestions(Workflow workflow) async {
    try {
      final response = await _dio.post(
        '/assistant/search',
        data: {
          'project': {
            'name': workflow.name,
            'workflows': [
              {
                'id': workflow.id,
                'name': workflow.name,
                'nodes': workflow.nodes.map((n) => {'id': n.id, 'type': n.type.name}).toList(),
              }
            ],
            'capabilities': workflow.description?.contains('rag') == true ? ['rag'] : [],
          }
        },
      );

      if (response.statusCode == 200) {
        final List<dynamic> suggestions = response.data['suggestions'];
        return suggestions.cast<String>();
      }
    } catch (e) {
      print('Error fetching suggestions: $e');
    }
    return [];
  }

  // Suggest next node based on context (keeping existing logic for now, but could be enhanced)
  Future<List<NodeSuggestion>> suggestNextNode(
    Workflow workflow,
    WorkflowNode currentNode,
  ) async {
    await Future.delayed(const Duration(milliseconds: 500));
    final suggestions = <NodeSuggestion>[];

    switch (currentNode.type) {
      case NodeType.start:
        suggestions.add(NodeSuggestion(
            type: NodeType.validator,
            reason: 'Validate input data before processing',
            confidence: 0.85));
        break;
      case NodeType.llm:
        suggestions.add(NodeSuggestion(
            type: NodeType.transform,
            reason: 'Format AI response',
            confidence: 0.85));
        break;
      default:
        suggestions.add(NodeSuggestion(
            type: NodeType.end,
            reason: 'Complete workflow',
            confidence: 0.60));
    }
    return suggestions;
  }

  // Generate workflow from natural language description
  Future<Workflow> generateWorkflowFromDescription(String description) async {
    final response = await _dio.post(
      '/assistant/generate',
      data: {'intent': description},
    );
    
    if (response.statusCode == 200) {
      final projectData = response.data['project'];
      // In a real app, we'd parse the ProjectDescriptor and return its primary workflow
      return ModelFactory.createWorkflow(
        name: projectData['name'] ?? 'Generated Workflow',
        description: description,
      );
    }

    return ModelFactory.createWorkflow(
      name: 'Generated Workflow',
      description: description,
    );
  }

  // Optimize workflow structure
  Future<List<WorkflowOptimization>> analyzeWorkflow(Workflow workflow) async {
    await Future.delayed(const Duration(seconds: 1));
    final optimizations = <WorkflowOptimization>[];

    if (workflow.nodes.length > 5) {
      optimizations.add(WorkflowOptimization(
        type: OptimizationType.parallelization,
        title: 'Add Parallel Processing',
        description: 'Nodes can be processed in parallel to improve performance',
        impact: 'high',
      ));
    }
    return optimizations;
  }
}
