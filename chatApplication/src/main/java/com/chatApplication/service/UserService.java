package com.chatApplication.service;

import com.chatApplication.model.User;
import com.chatApplication.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.stream.Collectors;

@Service
@Transactional
public class UserService {

    @Autowired
    private UserRepository userRepository;

    // Thread-safe collections for managing active users in memory
    private final ConcurrentHashMap<String, UserSession> activeSessions = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, String> sessionToUsername = new ConcurrentHashMap<>(); // sessionId -> username
    private final CopyOnWriteArrayList<String> activeUsernames = new CopyOnWriteArrayList<>();
    private final ReentrantReadWriteLock userLock = new ReentrantReadWriteLock();

    // Inner class to track user session details
    private static class UserSession {
        private final String sessionId;
        private final LocalDateTime loginTime;
        private String lastActivityTime;

        public UserSession(String sessionId) {
            this.sessionId = sessionId;
            this.loginTime = LocalDateTime.now();
            this.lastActivityTime = loginTime.toString();
        }

        public void updateActivity() {
            this.lastActivityTime = LocalDateTime.now().toString();
        }

        public String getSessionId() { return sessionId; }
        public LocalDateTime getLoginTime() { return loginTime; }
        public String getLastActivityTime() { return lastActivityTime; }
    }

    /**
     * Register a new user or reactivate existing user
     */
    @Transactional
    public User registerUser(String username, String sessionId) {
        userLock.writeLock().lock();
        try {
            // Validate username
            if (username == null || username.trim().isEmpty()) {
                throw new IllegalArgumentException("Username cannot be empty");
            }
            if (username.length() > 20) {
                throw new IllegalArgumentException("Username cannot exceed 20 characters");
            }
            if (username.matches(".*[<>%$].*")) {
                throw new IllegalArgumentException("Username contains invalid characters");
            }

            // Check if user already exists in database
            User user = userRepository.findByUsername(username);

            if (user == null) {
                // Create new user
                user = new User();
                user.setUsername(username);
                user.setJoinedAt(LocalDateTime.now());
                user.setActive(true);
                user = userRepository.save(user);
            } else if (!user.isActive()) {
                // Reactivate existing user
                user.setActive(true);
                user.setJoinedAt(LocalDateTime.now());
                user = userRepository.save(user);
            } else {
                // User already active - check if it's a reconnection
                if (sessionToUsername.containsValue(username)) {
                    throw new IllegalStateException("User already connected");
                }
            }

            // Add to active sessions
            addActiveUser(username, sessionId);

            return user;
        } finally {
            userLock.writeLock().unlock();
        }
    }

    /**
     * Add user to active sessions (thread-safe)
     */
    public void addActiveUser(String username, String sessionId) {
        userLock.writeLock().lock();
        try {
            if (!activeSessions.containsKey(sessionId)) {
                activeSessions.put(sessionId, new UserSession(sessionId));
                sessionToUsername.put(sessionId, username);
            }

            if (!activeUsernames.contains(username)) {
                activeUsernames.add(username);
            }
        } finally {
            userLock.writeLock().unlock();
        }
    }

    /**
     * Remove user from active sessions (thread-safe)
     */
    @Transactional
    public void removeActiveUser(String sessionId) {
        userLock.writeLock().lock();
        try {
            String username = sessionToUsername.remove(sessionId);
            activeSessions.remove(sessionId);

            if (username != null) {
                // Check if this username has any other active sessions
                boolean hasOtherSessions = sessionToUsername.containsValue(username);

                if (!hasOtherSessions) {
                    activeUsernames.remove(username);
                    // Update database
                    User user = userRepository.findByUsername(username);
                    if (user != null && user.isActive()) {
                        user.setActive(false);
                        userRepository.save(user);
                    }
                }
            }
        } finally {
            userLock.writeLock().unlock();
        }
    }

    /**
     * Clean up stale user entries (users with no active sessions)
     */
    private void cleanupStaleUsers() {
        userLock.writeLock().lock();
        try {
            // Get currently active usernames from sessions
            Set<String> activeUsernamesFromSessions = new HashSet<>(sessionToUsername.values());

            // Remove usernames that no longer have active sessions
            activeUsernames.removeIf(username -> !activeUsernamesFromSessions.contains(username));

            // Update database for users with no active sessions
            List<User> activeUsersInDb = userRepository.findByActiveTrue();
            for (User user : activeUsersInDb) {
                if (!activeUsernamesFromSessions.contains(user.getUsername())) {
                    user.setActive(false);
                    userRepository.save(user);
                }
            }
        } finally {
            userLock.writeLock().unlock();
        }
    }

    /**
     * Get all currently active usernames (thread-safe)
     */
    public List<String> getActiveUsernames() {
        userLock.readLock().lock();
        try {
            return new ArrayList<>(activeUsernames);
        } finally {
            userLock.readLock().unlock();
        }
    }

    /**
     * Get all active users with their details
     */
    public List<User> getActiveUsers() {
        userLock.readLock().lock();
        try {
            return userRepository.findByActiveTrue();
        } finally {
            userLock.readLock().unlock();
        }
    }

    /**
     * Check if a user is currently active
     */
    public boolean isUserActive(String username) {
        userLock.readLock().lock();
        try {
            return activeUsernames.contains(username);
        } finally {
            userLock.readLock().unlock();
        }
    }

    /**
     * Update user's last activity time
     */
    public void updateUserActivity(String sessionId) {
        userLock.writeLock().lock();
        try {
            UserSession session = activeSessions.get(sessionId);
            if (session != null) {
                session.updateActivity();
            }
        } finally {
            userLock.writeLock().unlock();
        }
    }

    /**
     * Get user by username
     */
    @Transactional(readOnly = true)
    public User getUserByUsername(String username) {
        return userRepository.findByUsername(username);
    }

    /**
     * Get all users (for admin purposes)
     */
    @Transactional(readOnly = true)
    public List<User> getAllUsers() {
        return userRepository.findAll();
    }

    /**
     * Get recently joined users (last 24 hours)
     */
    @Transactional(readOnly = true)
    public List<User> getRecentUsers() {
        LocalDateTime twentyFourHoursAgo = LocalDateTime.now().minusHours(24);
        return userRepository.findByJoinedAtAfter(twentyFourHoursAgo);
    }

    /**
     * Deactivate user (ban or timeout)
     */
    @Transactional
    public void deactivateUser(String username) {
        userLock.writeLock().lock();
        try {
            User user = userRepository.findByUsername(username);
            if (user != null) {
                user.setActive(false);
                userRepository.save(user);
                activeUsernames.remove(username);

                // Remove all sessions for this user
                sessionToUsername.entrySet().removeIf(entry -> entry.getValue().equals(username));
            }
        } finally {
            userLock.writeLock().unlock();
        }
    }

    /**
     * Get active user count
     */
    public int getActiveUserCount() {
        userLock.readLock().lock();
        try {
            return activeUsernames.size();
        } finally {
            userLock.readLock().unlock();
        }
    }

    /**
     * Get total registered user count
     */
    @Transactional(readOnly = true)
    public long getTotalUserCount() {
        return userRepository.count();
    }

    /**
     * Validate username format
     */
    public boolean isValidUsername(String username) {
        if (username == null || username.trim().isEmpty()) {
            return false;
        }
        if (username.length() < 3 || username.length() > 20) {
            return false;
        }
        if (!username.matches("^[a-zA-Z0-9_]+$")) {
            return false;
        }
        return true;
    }

    /**
     * Update user's online status
     */
    @Transactional
    public void updateUserStatus(String username, boolean isActive) {
        userLock.writeLock().lock();
        try {
            User user = userRepository.findByUsername(username);
            if (user != null) {
                user.setActive(isActive);
                userRepository.save(user);

                if (isActive && !activeUsernames.contains(username)) {
                    activeUsernames.add(username);
                } else if (!isActive) {
                    activeUsernames.remove(username);
                }
            }
        } finally {
            userLock.writeLock().unlock();
        }
    }

    /**
     * Get session information for a user
     */
    public String getUserSessionId(String username) {
        userLock.readLock().lock();
        try {
            for (Map.Entry<String, String> entry : sessionToUsername.entrySet()) {
                if (entry.getValue().equals(username)) {
                    return entry.getKey();
                }
            }
            return null;
        } finally {
            userLock.readLock().unlock();
        }
    }

    /**
     * Broadcast user join/leave events to all connected clients
     */
    public void notifyUserStatusChange(String username, boolean joined) {
        String statusMessage = joined ?
                username + " joined the chat!" :
                username + " left the chat.";
        System.out.println("User status change: " + statusMessage);
    }

    /**
     * Clean up inactive sessions (can be called by a scheduled task)
     */
    @Transactional
    public void cleanupInactiveSessions() {
        userLock.writeLock().lock();
        try {
            LocalDateTime timeout = LocalDateTime.now().minusMinutes(30);

            List<String> sessionsToRemove = new ArrayList<>();

            for (Map.Entry<String, UserSession> entry : activeSessions.entrySet()) {
                UserSession session = entry.getValue();
                LocalDateTime lastActivity = LocalDateTime.parse(session.getLastActivityTime());
                if (lastActivity.isBefore(timeout)) {
                    sessionsToRemove.add(entry.getKey());
                }
            }

            // Remove expired sessions
            for (String sessionId : sessionsToRemove) {
                String username = sessionToUsername.remove(sessionId);
                activeSessions.remove(sessionId);

                if (username != null && !sessionToUsername.containsValue(username)) {
                    activeUsernames.remove(username);
                    User user = userRepository.findByUsername(username);
                    if (user != null && user.isActive()) {
                        user.setActive(false);
                        userRepository.save(user);
                    }
                }
            }
        } finally {
            userLock.writeLock().unlock();
        }
    }
}