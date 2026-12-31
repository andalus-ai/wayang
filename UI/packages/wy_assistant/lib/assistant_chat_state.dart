import 'dart:async';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_riverpod/legacy.dart';
import 'package:uuid/uuid.dart';
import 'dart:convert';
import 'chat_message.dart';
import 'assistant_socket_service.dart';
import 'a2ui_service.dart';

final assistantSocketProvider = Provider((ref) => AssistantSocketService());

final assistantChatProvider =
    StateNotifierProvider<AssistantChatNotifier, List<ChatMessage>>((ref) {
  final socketService = ref.watch(assistantSocketProvider);
  final a2uiService = ref.watch(a2uiServiceProvider);
  return AssistantChatNotifier(socketService, a2uiService);
});

final assistantPanelVisibilityProvider = StateProvider<bool>((ref) => false);

class AssistantChatNotifier extends StateNotifier<List<ChatMessage>> {
  final AssistantSocketService _socketService;
  final A2UIService _a2uiService;
  StreamSubscription? _messageSubscription;
  StreamSubscription? _statusSubscription;
  String? _currentStreamingId;

  AssistantChatNotifier(this._socketService, this._a2uiService) : super([]) {
    _init();
  }

  Future<void> _init() async {
    await _socketService.connect();
    _messageSubscription = _socketService.messageStream.listen(_onMessageReceived);
    _statusSubscription = _socketService.statusStream.listen(_onStatusChanged);
    
    // Initial status check
    _onStatusChanged(_socketService.status);
  }

  void _onStatusChanged(SocketStatus status) {
    String? systemMsg;

    switch (status) {
      case SocketStatus.connecting:
        systemMsg = 'Connecting to Wayang Assistant...';
        break;
      case SocketStatus.connected:
        systemMsg = 'Connected and ready.';
        break;
      case SocketStatus.error:
        systemMsg = 'Connection lost. Retrying...';
        break;
      case SocketStatus.disconnected:
        systemMsg = 'Assistant disconnected.';
        break;
    }

    _addSystemMessage(systemMsg);

    if (status != SocketStatus.connected) {
      _currentStreamingId = null;
    }
  }

  void _addSystemMessage(String content) {
    state = [
      ...state,
      ChatMessage(
        id: const Uuid().v4(),
        userId: 'system',
        userName: 'System',
        message: content,
        timestamp: DateTime.now(),
        type: ChatMessageType.system,
      ),
    ];
  }

  void _onMessageReceived(String chunk) {
    // Try parsing as A2UI JSON payload
    try {
      final decoded = jsonDecode(chunk);
      if (decoded is Map<String, dynamic> && decoded['a2ui'] == true) {
        _a2uiService.executeCommand(decoded);
        final action = decoded['action'];
        final data = decoded['data'] ?? {};
        final name = data['name'] ?? data['type'] ?? action;
        _addSystemMessage('Agent executed: $action ($name)');
        return; // Don't process this chunk as a regular text message
      }
    } catch (_) {
      // Not a valid JSON payload, proceed as normal text stream chunk
    }

    if (_currentStreamingId == null) {
      final newId = const Uuid().v4();
      _currentStreamingId = newId;
      state = [
        ...state,
        ChatMessage(
          id: newId,
          userId: 'assistant',
          userName: 'Wayang Assistant',
          message: chunk,
          timestamp: DateTime.now(),
          type: ChatMessageType.system,
        ),
      ];
    } else {
      state = [
        for (final msg in state)
          if (msg.id == _currentStreamingId)
            ChatMessage(
              id: msg.id,
              userId: msg.userId,
              userName: msg.userName,
              message: msg.message + chunk,
              timestamp: msg.timestamp,
              type: msg.type,
              systemType: msg.systemType,
              replyToId: msg.replyToId,
            )
          else
            msg,
      ];
    }
  }

  void sendMessage(String message) {
    const sessionId = 'current-session'; 
    const userId = 'user-123';
    
    state = [
      ...state,
      ChatMessage(
        id: const Uuid().v4(),
        userId: userId,
        userName: 'You',
        message: message,
        timestamp: DateTime.now(),
        type: ChatMessageType.user,
      ),
    ];

    _currentStreamingId = null;

    if (message == '/test-a2ui') {
      _addSystemMessage('Running local A2UI test...');
      
      // Simulate A2UI payloads from the backend
      Future.delayed(const Duration(milliseconds: 500), () {
        _onMessageReceived(jsonEncode({
          "a2ui": true,
          "action": "ADD_NODE",
          "data": { "type": "endpoint-timer", "name": "Every 5 mins" }
        }));
      });
      Future.delayed(const Duration(milliseconds: 1000), () {
        _onMessageReceived(jsonEncode({
          "a2ui": true,
          "action": "ADD_NODE",
          "data": { "type": "bpm-user-task", "name": "Manager Approval" }
        }));
      });
      Future.delayed(const Duration(milliseconds: 1500), () {
        _onMessageReceived(jsonEncode({
          "a2ui": true,
          "action": "AUTO_LAYOUT",
          "data": {}
        }));
      });
      return;
    }

    if (!_socketService.isConnected) {
      _addSystemMessage('Cannot send to backend: Not connected.');
      return;
    }

    _socketService.sendMessage(sessionId, message);
  }

  @override
  void dispose() {
    _messageSubscription?.cancel();
    _statusSubscription?.cancel();
    _socketService.dispose();
    super.dispose();
  }
}
