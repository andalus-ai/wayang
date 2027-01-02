import 'package:material_ui/material_ui.dart';

import 'chat_message.dart';

class ChatMessageBubble extends StatelessWidget {
  final ChatMessage message;
  final bool isCurrentUser;
  final Color userColor;
  final Function(String)? onReply;

  const ChatMessageBubble({
    super.key,
    required this.message,
    required this.isCurrentUser,
    required this.userColor,
    this.onReply,
  });

  @override
  Widget build(BuildContext context) {
    final isAssistant = message.userId == 'assistant';

    return Container(
      margin: const EdgeInsets.symmetric(vertical: 8, horizontal: 8),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        mainAxisAlignment: isCurrentUser
            ? MainAxisAlignment.end
            : MainAxisAlignment.start,
        children: [
          if (!isCurrentUser) ...[
            _buildAvatar(isAssistant),
            const SizedBox(width: 10),
          ],
          Flexible(
            child: Column(
              crossAxisAlignment: isCurrentUser
                  ? CrossAxisAlignment.end
                  : CrossAxisAlignment.start,
              children: [
                if (!isCurrentUser)
                  Padding(
                    padding: const EdgeInsets.only(left: 4, bottom: 4),
                    child: Text(
                      message.userName,
                      style: const TextStyle(
                        color: Color(0xFF5D4037), // BatikColors.wood
                        fontSize: 12,
                        fontWeight: FontWeight.bold,
                      ),
                    ),
                  ),
                Container(
                  padding: const EdgeInsets.symmetric(
                    horizontal: 16,
                    vertical: 12,
                  ),
                  decoration: BoxDecoration(
                    color: isCurrentUser
                        ? const Color(0xFF3E2723) // BatikColors.leather
                        : const Color(0xFFF4EBD0), // BatikColors.parchment
                    boxShadow: [
                      BoxShadow(
                        color: Colors.black.withOpacity(0.05),
                        blurRadius: 5,
                        offset: const Offset(0, 2),
                      ),
                    ],
                    borderRadius: BorderRadius.circular(16).copyWith(
                      bottomLeft: isCurrentUser
                          ? const Radius.circular(16)
                          : const Radius.circular(4),
                      bottomRight: isCurrentUser
                          ? const Radius.circular(4)
                          : const Radius.circular(16),
                    ),
                    border: !isCurrentUser
                        ? Border.all(
                            color: const Color(0xFFE0D4B0),
                          ) // Darker parchment
                        : null,
                  ),
                  child: Text(
                    message.message,
                    style: TextStyle(
                      color: isCurrentUser
                          ? Colors.white
                          : const Color(0xFF3E2723),
                      fontSize: 14,
                      height: 1.4,
                    ),
                  ),
                ),
                Padding(
                  padding: const EdgeInsets.only(top: 6, left: 4, right: 4),
                  child: Text(
                    _formatTime(message.timestamp),
                    style: TextStyle(color: Colors.grey.shade500, fontSize: 10),
                  ),
                ),
              ],
            ),
          ),
          if (isCurrentUser) ...[
            const SizedBox(width: 10),
            _buildAvatar(false),
          ],
        ],
      ),
    );
  }

  Widget _buildAvatar(bool isAssistant) {
    return Container(
      decoration: BoxDecoration(
        shape: BoxShape.circle,
        gradient: isAssistant
            ? const LinearGradient(
                colors: [Color(0xFF3E2723), Color(0xFFA0522D)],
                begin: Alignment.topLeft,
                end: Alignment.bottomRight,
              )
            : null,
        color: !isAssistant ? userColor : null,
        border: isAssistant
            ? Border.all(color: const Color(0xFFD4AF37), width: 1.5)
            : null,
      ),
      child: CircleAvatar(
        radius: 18,
        backgroundColor: Colors.transparent,
        child: isAssistant
            ? const Icon(Icons.psychology, color: Color(0xFFF4EBD0), size: 20)
            : Text(
                message.userName.isNotEmpty
                    ? message.userName.substring(0, 1).toUpperCase()
                    : '?',
                style: const TextStyle(
                  color: Colors.white,
                  fontSize: 14,
                  fontWeight: FontWeight.bold,
                ),
              ),
      ),
    );
  }

  String _formatTime(DateTime timestamp) {
    final now = DateTime.now();
    final difference = now.difference(timestamp);

    if (difference.inSeconds < 60) return 'Just now';
    if (difference.inMinutes < 60) return '${difference.inMinutes}m ago';
    if (difference.inHours < 24) return '${difference.inHours}h ago';
    return '${difference.inDays}d ago';
  }
}
