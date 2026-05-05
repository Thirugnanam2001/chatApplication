package com.chatApplication.controller;

import com.chatApplication.model.ChatMessage;
import com.chatApplication.service.ChatService;
import com.chatApplication.service.UserService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.handler.annotation.SendTo;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ResponseBody;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Controller
public class ChatController {

    @Autowired
    private ChatService chatService;

    @Autowired
    private UserService userService;

    @GetMapping("/")
    public String index() {
        return "index";
    }

    @GetMapping("/favicon.ico")
    @ResponseBody
    public String favicon() {
        return ""; // Return empty to avoid 404
    }

    @MessageMapping("/chat.sendMessage")
    @SendTo("/topic/public")
    public ChatMessage sendMessage(@Payload ChatMessage chatMessage) {
        chatMessage.setTimestamp(LocalDateTime.now());
        chatMessage.setMessageType("CHAT");

        return chatService.saveMessage(
                chatMessage.getUsername(),
                chatMessage.getContent(),
                "CHAT"
        );
    }

    @MessageMapping("/chat.addUser")
    @SendTo("/topic/public")
    public ChatMessage addUser(@Payload ChatMessage chatMessage,
                               SimpMessageHeaderAccessor headerAccessor) {

        String username = chatMessage.getUsername();
        String sessionId = headerAccessor.getSessionId();

        // Validate username
        if (!userService.isValidUsername(username)) {
            ChatMessage errorMessage = new ChatMessage();
            errorMessage.setMessageType("ERROR");
            errorMessage.setContent("Invalid username! Use 3-20 characters (letters, numbers, underscore)");
            errorMessage.setUsername("System");
            errorMessage.setTimestamp(LocalDateTime.now());
            return errorMessage;
        }

        // Check if user is already active
        if (userService.isUserActive(username)) {
            ChatMessage errorMessage = new ChatMessage();
            errorMessage.setMessageType("ERROR");
            errorMessage.setContent("Username already taken! Please choose another one.");
            errorMessage.setUsername("System");
            errorMessage.setTimestamp(LocalDateTime.now());
            return errorMessage;
        }

        // Store username in session
        headerAccessor.getSessionAttributes().put("username", username);

        // Register user
        userService.addActiveUser(username, sessionId);

        // Create join message
        chatMessage.setTimestamp(LocalDateTime.now());
        chatMessage.setMessageType("JOIN");
        chatMessage.setContent(username + " joined the chat!");

        // Save join message to database
        return chatService.saveMessage(
                username,
                chatMessage.getContent(),
                "JOIN"
        );
    }

    @GetMapping("/api/recent-messages")
    @ResponseBody
    public List<ChatMessage> getRecentMessages() {
        return chatService.getRecentMessages();
    }

    @GetMapping("/api/active-users")
    @ResponseBody
    public Map<String, Object> getActiveUsers() {
        Map<String, Object> response = new HashMap<>();
        response.put("users", userService.getActiveUsernames());
        response.put("count", userService.getActiveUserCount());
        response.put("totalRegistered", userService.getTotalUserCount());
        return response;
    }
}
