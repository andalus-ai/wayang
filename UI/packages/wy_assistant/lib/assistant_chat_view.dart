import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import 'assistant_chat_state.dart';
import 'assistant_socket_service.dart';
import 'chat_message_bubble.dart';

class AssistantChatView extends ConsumerStatefulWidget {
  const AssistantChatView({super.key});

  @override
  ConsumerState<AssistantChatView> createState() => _AssistantChatViewState();
}

class _AssistantChatViewState extends ConsumerState<AssistantChatView> {
  final _chatController = TextEditingController();
  final _scrollController = ScrollController();

  @override
  void dispose() {
    _chatController.dispose();
    _scrollController.dispose();
    super.dispose();
  }

  void _scrollToBottom() {
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (_scrollController.hasClients) {
        _scrollController.animateTo(
          _scrollController.position.maxScrollExtent,
          duration: const Duration(milliseconds: 300),
          curve: Curves.easeOut,
        );
      }
    });
  }

  @override
  Widget build(BuildContext context) {
    final chatMessages = ref.watch(assistantChatProvider);
    _scrollToBottom();

    return Column(
      children: [
        Expanded(
          child: chatMessages.isEmpty
              ? _buildEmptyChat()
              : ListView.builder(
                  controller: _scrollController,
                  padding: const EdgeInsets.all(16),
                  itemCount: chatMessages.length,
                  itemBuilder: (context, index) {
                    final message = chatMessages[index];
                    return ChatMessageBubble(
                      message: message,
                      isCurrentUser: message.userId != 'assistant',
                      userColor: Colors.brown.shade400,
                    );
                  },
                ),
        ),
        _buildChatInput(),
      ],
    );
  }

  Widget _buildEmptyChat() {
    return Center(
      child: Column(
        mainAxisAlignment: MainAxisAlignment.center,
        children: [
          Icon(
            Icons.chat_bubble_outline,
            size: 64,
            color: Colors.brown.shade100,
          ),
          const SizedBox(height: 16),
          Text(
            'Ask me anything about Wayang!',
            style: TextStyle(color: Colors.brown.shade300, fontSize: 16),
          ),
          const SizedBox(height: 8),
          Padding(
            padding: const EdgeInsets.symmetric(horizontal: 32),
            child: Text(
              'Try: "How do I build a RAG workflow?"',
              textAlign: TextAlign.center,
              style: TextStyle(color: Colors.brown.shade200, fontSize: 14),
            ),
          ),
        ],
      ),
    );
  }

  Widget _buildChatInput() {
    return Container(
      padding: const EdgeInsets.all(16),
      decoration: BoxDecoration(
        color: const Color(0xFFFDFBF7), // Creamy white
        boxShadow: [
          BoxShadow(
            color: Colors.black.withOpacity(0.05),
            blurRadius: 10,
            offset: const Offset(0, -2),
          ),
        ],
      ),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          // Connection Status Bar
          Consumer(
            builder: (context, ref, child) {
              final socket = ref.watch(assistantSocketProvider);
              final status = socket.status;

              if (status == SocketStatus.connected)
                return const SizedBox.shrink();

              final color = status == SocketStatus.error
                  ? Colors.red
                  : Colors.orange;
              final text = status == SocketStatus.error
                  ? 'Offline (Retrying)'
                  : 'Connecting...';

              return Padding(
                padding: const EdgeInsets.only(bottom: 8),
                child: Row(
                  children: [
                    SizedBox(
                      width: 12,
                      height: 12,
                      child: CircularProgressIndicator(
                        strokeWidth: 2,
                        color: color,
                      ),
                    ),
                    const SizedBox(width: 8),
                    Text(
                      text,
                      style: TextStyle(
                        color: color,
                        fontSize: 11,
                        fontWeight: FontWeight.bold,
                      ),
                    ),
                  ],
                ),
              );
            },
          ),
          Row(
            children: [
              Expanded(
                child: Consumer(
                  builder: (context, ref, child) {
                    final isConnected = ref
                        .watch(assistantSocketProvider)
                        .isConnected;
                    return TextField(
                      controller: _chatController,
                      enabled: isConnected,
                      decoration: InputDecoration(
                        hintText: isConnected
                            ? 'Type your message...'
                            : 'Connecting...',
                        border: OutlineInputBorder(
                          borderRadius: BorderRadius.circular(24),
                          borderSide: BorderSide(color: Colors.brown.shade100),
                        ),
                        enabledBorder: OutlineInputBorder(
                          borderRadius: BorderRadius.circular(24),
                          borderSide: BorderSide(color: Colors.brown.shade50),
                        ),
                        focusedBorder: OutlineInputBorder(
                          borderRadius: BorderRadius.circular(24),
                          borderSide: const BorderSide(
                            color: Color(0xFFCC7722),
                          ), // BatikColors.ochre
                        ),
                        filled: true,
                        fillColor: Colors.white,
                        contentPadding: const EdgeInsets.symmetric(
                          horizontal: 20,
                          vertical: 10,
                        ),
                      ),
                      onSubmitted: (_) =>
                          isConnected ? _sendChatMessage() : null,
                    );
                  },
                ),
              ),
              const SizedBox(width: 8),
              Consumer(
                builder: (context, ref, child) {
                  final isConnected = ref
                      .watch(assistantSocketProvider)
                      .isConnected;
                  return CircleAvatar(
                    backgroundColor: isConnected
                        ? const Color(0xFF3E2723)
                        : Colors.brown.shade200,
                    child: IconButton(
                      icon: const Icon(
                        Icons.send,
                        color: Color(0xFFF4EBD0),
                        size: 20,
                      ),
                      onPressed: isConnected ? _sendChatMessage : null,
                    ),
                  );
                },
              ),
            ],
          ),
        ],
      ),
    );
  }

  void _sendChatMessage() {
    final text = _chatController.text.trim();
    if (text.isEmpty) return;

    ref.read(assistantChatProvider.notifier).sendMessage(text);
    _chatController.clear();
  }
}
