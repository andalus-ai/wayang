import 'dart:async';
import 'dart:convert';
import 'dart:io';
import 'package:logging/logging.dart';

enum SocketStatus { disconnected, connecting, connected, error }

class AssistantSocketService {
  final _log = Logger('AssistantSocketService');
  final String _baseUrl = 'ws://localhost:31713/api/v1/assistant/chat-stream';
  
  WebSocket? _socket;
  final _messageController = StreamController<String>.broadcast();
  final _statusController = StreamController<SocketStatus>.broadcast();
  
  SocketStatus _status = SocketStatus.disconnected;
  int _reconnectAttempts = 0;
  Timer? _reconnectTimer;

  Stream<String> get messageStream => _messageController.stream;
  Stream<SocketStatus> get statusStream => _statusController.stream;
  SocketStatus get status => _status;
  bool get isConnected => _status == SocketStatus.connected;

  Future<void> connect() async {
    if (_status == SocketStatus.connected || _status == SocketStatus.connecting) return;

    _updateStatus(SocketStatus.connecting);
    try {
      _log.info('Connecting to Assistant WebSocket: $_baseUrl');
      _socket = await WebSocket.connect(_baseUrl).timeout(const Duration(seconds: 5));
      _status = SocketStatus.connected;
      _reconnectAttempts = 0;
      _updateStatus(SocketStatus.connected);
      
      _socket!.listen(
        (data) {
          if (data is String) {
            _messageController.add(data);
          }
        },
        onError: (error) {
          _log.severe('WebSocket error: $error');
          _handleDisconnect(isError: true);
        },
        onDone: () {
          _log.info('WebSocket closed');
          _handleDisconnect();
        },
      );
    } catch (e) {
      _log.severe('Connection failed: $e');
      _handleDisconnect(isError: true);
    }
  }

  void _updateStatus(SocketStatus newStatus) {
    _status = newStatus;
    _statusController.add(newStatus);
  }

  void _handleDisconnect({bool isError = false}) {
    _socket = null;
    _updateStatus(isError ? SocketStatus.error : SocketStatus.disconnected);
    _reconnect();
  }

  void _reconnect() {
    if (_reconnectTimer?.isActive ?? false) return;
    
    _reconnectAttempts++;
    final delay = Duration(seconds: (_reconnectAttempts * 2).clamp(2, 30));
    _log.info('Scheduling reconnect in ${delay.inSeconds}s (attempt $_reconnectAttempts)');
    
    _reconnectTimer = Timer(delay, () => connect());
  }

  void sendMessage(String sessionId, String message) {
    if (!isConnected || _socket == null) {
      _log.warning('Attempted to send message while disconnected');
      return;
    }

    final payload = jsonEncode({
      'sessionId': sessionId,
      'message': message,
    });
    
    _socket!.add(payload);
  }

  void disconnect() {
    _reconnectTimer?.cancel();
    _socket?.close();
    _socket = null;
    _updateStatus(SocketStatus.disconnected);
  }

  void dispose() {
    disconnect();
    _messageController.close();
    _statusController.close();
  }
}
