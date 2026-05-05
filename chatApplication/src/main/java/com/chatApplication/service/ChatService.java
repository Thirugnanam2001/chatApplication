package com.chatApplication.service;

import com.chatApplication.model.ChatMessage;
import com.chatApplication.repository.ChatMessageRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import java.time.LocalDateTime;
import java.util.List;

@Service
public class ChatService {

    @Autowired
    private ChatMessageRepository messageRepository;

    public ChatMessage saveMessage(String username, String content, String messageType) {
        ChatMessage message = new ChatMessage();
        message.setUsername(username);
        message.setContent(content);
        message.setTimestamp(LocalDateTime.now());
        message.setMessageType(messageType);

        return messageRepository.save(message);
    }

    public List<ChatMessage> getRecentMessages() {
        return messageRepository.findTop50ByOrderByTimestampDesc();
    }
}


