// Global variables
let stompClient = null;
let currentUser = null;
let reconnectAttempts = 0;
const maxReconnectAttempts = 3;
let activeUsersInterval = null;

// Wait for page to load completely
document.addEventListener('DOMContentLoaded', function() {
    console.log('Page loaded, initializing chat...');

    // Add enter key listener for username input
    const usernameInput = document.getElementById('username');
    if (usernameInput) {
        usernameInput.addEventListener('keypress', function(e) {
            if (e.key === 'Enter') {
                connect();
            }
        });
    }
});

// Connect to WebSocket
function connect() {
    const username = document.getElementById('username').value.trim();

    if (!username) {
        showError('Please enter a username');
        return;
    }

    if (username.length > 20) {
        showError('Username must be less than 20 characters');
        return;
    }

    if (username.length < 3) {
        showError('Username must be at least 3 characters');
        return;
    }

    currentUser = username;

    // Show connecting status
    const joinBtn = document.getElementById('join-btn');
    joinBtn.textContent = 'Connecting...';
    joinBtn.disabled = true;

    try {
        // Create SockJS connection
        const socket = new SockJS('/chat-websocket');

        // Create STOMP client
        stompClient = Stomp.over(socket);

        // Disable debug logging (optional)
        stompClient.debug = null;

        // Connect with timeout
        const connectTimeout = setTimeout(function() {
            if (stompClient && !stompClient.connected) {
                showError('Connection timeout. Please try again.');
                joinBtn.textContent = 'Join Chat';
                joinBtn.disabled = false;
            }
        }, 10000);

        // Connect to STOMP endpoint
        stompClient.connect({},
            function(frame) {
                clearTimeout(connectTimeout);
                console.log('Connected: ' + frame);
                onConnected();
                joinBtn.textContent = 'Join Chat';
                joinBtn.disabled = false;
                reconnectAttempts = 0;
            },
            function(error) {
                clearTimeout(connectTimeout);
                console.error('Connection error:', error);
                showError('Failed to connect to chat server. Please try again.');
                joinBtn.textContent = 'Join Chat';
                joinBtn.disabled = false;
                stompClient = null;
            }
        );
    } catch (error) {
        console.error('Error creating connection:', error);
        showError('Connection error: ' + error.message);
        joinBtn.textContent = 'Join Chat';
        joinBtn.disabled = false;
    }
}

function onConnected() {
    console.log('Successfully connected to WebSocket');

    // Subscribe to public topic
    stompClient.subscribe('/topic/public', function(payload) {
        const message = JSON.parse(payload.body);
        displayMessage(message);
    });

    // Send user join event
    const joinMessage = {
        username: currentUser,
        content: "",
        messageType: "JOIN"
    };

    stompClient.send("/app/chat.addUser", {}, JSON.stringify(joinMessage));

    // Update UI
    document.getElementById('login-screen').classList.add('hidden');
    document.getElementById('chat-screen').classList.remove('hidden');
    document.getElementById('current-username').textContent = currentUser;
    document.getElementById('connection-status').textContent = 'Connected';

    // Load recent messages
    loadRecentMessages();

    // Start polling for active users
    startActiveUsersPolling();

    // Focus on message input
    setTimeout(function() {
        const messageInput = document.getElementById('message-input');
        if (messageInput) {
            messageInput.focus();
            // Add enter key listener for message input
            messageInput.removeEventListener('keypress', handleMessageKeyPress);
            messageInput.addEventListener('keypress', handleMessageKeyPress);
        }
    }, 100);
}

function handleMessageKeyPress(e) {
    if (e.key === 'Enter' && !e.shiftKey) {
        e.preventDefault();
        sendMessage();
    }
}

function sendMessage() {
    const messageInput = document.getElementById('message-input');
    const content = messageInput.value.trim();

    if (!content) {
        return;
    }

    if (!stompClient || !stompClient.connected) {
        showError('Not connected to chat server. Please reconnect.');
        return;
    }

    const chatMessage = {
        username: currentUser,
        content: content,
        messageType: "CHAT"
    };

    try {
        stompClient.send("/app/chat.sendMessage", {}, JSON.stringify(chatMessage));
        messageInput.value = '';
        messageInput.focus();
    } catch (error) {
        console.error('Error sending message:', error);
        showError('Failed to send message. Please try again.');
    }
}

function displayMessage(message) {
    const chatMessages = document.getElementById('chat-messages');
    if (!chatMessages) return;

    const messageDiv = document.createElement('div');

    const timestamp = message.timestamp ? new Date(message.timestamp).toLocaleTimeString() : new Date().toLocaleTimeString();

    if (message.messageType === 'JOIN') {
        messageDiv.className = 'join-message';
        messageDiv.innerHTML = `
            <span>✨ ${escapeHtml(message.content)} ✨</span>
        `;
    } else if (message.messageType === 'LEAVE') {
        messageDiv.className = 'leave-message';
        messageDiv.innerHTML = `
            <span>👋 ${escapeHtml(message.content)} 👋</span>
        `;
    } else if (message.messageType === 'ERROR') {
        messageDiv.className = 'join-message';
        messageDiv.style.backgroundColor = '#f8d7da';
        messageDiv.style.color = '#721c24';
        messageDiv.innerHTML = `
            <span>⚠️ ${escapeHtml(message.content)} ⚠️</span>
        `;
    } else {
        const isOwnMessage = message.username === currentUser;
        messageDiv.className = `message ${isOwnMessage ? 'message-own' : 'message-other'}`;

        messageDiv.innerHTML = `
            <div class="message-content">
                <div class="message-header">
                    <span class="message-username">${escapeHtml(message.username)}</span>
                    <span class="message-time">${timestamp}</span>
                </div>
                <div class="message-text">${escapeHtml(message.content)}</div>
            </div>
        `;
    }

    chatMessages.appendChild(messageDiv);
    chatMessages.scrollTop = chatMessages.scrollHeight;
}

function loadRecentMessages() {
    console.log('Loading recent messages...');
    fetch('/api/recent-messages')
        .then(response => {
            if (!response.ok) {
                throw new Error(`HTTP ${response.status}: ${response.statusText}`);
            }
            return response.json();
        })
        .then(messages => {
            const chatMessages = document.getElementById('chat-messages');
            if (!chatMessages) return;

            chatMessages.innerHTML = '';
            if (messages && messages.length > 0) {
                messages.reverse().forEach(message => displayMessage(message));
                console.log(`Loaded ${messages.length} recent messages`);
            } else {
                // Show welcome message
                const welcomeDiv = document.createElement('div');
                welcomeDiv.className = 'join-message';
                welcomeDiv.innerHTML = '<span>🎉 Welcome to the chat! Say hello to everyone 🎉</span>';
                chatMessages.appendChild(welcomeDiv);
            }
        })
        .catch(error => {
            console.error('Error loading messages:', error);
            // Don't show error to user, just display empty chat
            const chatMessages = document.getElementById('chat-messages');
            if (chatMessages && chatMessages.children.length === 0) {
                const welcomeDiv = document.createElement('div');
                welcomeDiv.className = 'join-message';
                welcomeDiv.innerHTML = '<span>💬 Start chatting! Type a message below 💬</span>';
                chatMessages.appendChild(welcomeDiv);
            }
        });
}

function loadActiveUsers() {
    fetch('/api/active-users')
        .then(response => {
            if (!response.ok) {
                throw new Error(`HTTP ${response.status}`);
            }
            return response.json();
        })
        .then(data => {
            const usersList = document.getElementById('active-users');
            const userCount = document.getElementById('user-count');

            if (userCount) {
                userCount.textContent = data.count || 0;
            }

            if (usersList) {
                usersList.innerHTML = '';
                if (data.users && data.users.length > 0) {
                    data.users.forEach(username => {
                        const userDiv = document.createElement('div');
                        userDiv.className = 'user-item';
                        const avatarLetter = username.charAt(0).toUpperCase();
                        userDiv.innerHTML = `
                            <div class="user-avatar">${escapeHtml(avatarLetter)}</div>
                            <div class="user-name">${escapeHtml(username)}</div>
                            <div class="user-status"></div>
                        `;
                        usersList.appendChild(userDiv);
                    });
                } else {
                    const emptyDiv = document.createElement('div');
                    emptyDiv.className = 'user-item';
                    emptyDiv.innerHTML = '<div class="user-name">No other users online</div>';
                    usersList.appendChild(emptyDiv);
                }
            }
        })
        .catch(error => {
            console.error('Error loading users:', error);
        });
}

function startActiveUsersPolling() {
    // Clear existing interval if any
    if (activeUsersInterval) {
        clearInterval(activeUsersInterval);
    }
    // Load immediately
    loadActiveUsers();
    // Then every 5 seconds
    activeUsersInterval = setInterval(loadActiveUsers, 5000);
}

function logout() {
    // Stop polling
    if (activeUsersInterval) {
        clearInterval(activeUsersInterval);
        activeUsersInterval = null;
    }

    if (stompClient && stompClient.connected) {
        try {
            // Send leave message
            const leaveMessage = {
                username: currentUser,
                content: currentUser + " left the chat",
                messageType: "LEAVE"
            };
            stompClient.send("/app/chat.sendMessage", {}, JSON.stringify(leaveMessage));

            // Disconnect
            setTimeout(function() {
                if (stompClient) {
                    stompClient.disconnect();
                }
            }, 100);
        } catch (error) {
            console.error('Error during logout:', error);
        }
    }

    // Reset UI
    const loginScreen = document.getElementById('login-screen');
    const chatScreen = document.getElementById('chat-screen');
    const usernameInput = document.getElementById('username');
    const errorDiv = document.getElementById('login-error');
    const chatMessages = document.getElementById('chat-messages');

    if (loginScreen) loginScreen.classList.remove('hidden');
    if (chatScreen) chatScreen.classList.add('hidden');
    if (usernameInput) usernameInput.value = '';
    if (errorDiv) errorDiv.textContent = '';
    if (chatMessages) chatMessages.innerHTML = '';

    currentUser = null;
    stompClient = null;
}

function showError(message) {
    const errorDiv = document.getElementById('login-error');
    if (errorDiv) {
        errorDiv.textContent = message;
        errorDiv.style.color = '#e74c3c';
        errorDiv.style.backgroundColor = '#fef2f2';
        errorDiv.style.padding = '10px';
        errorDiv.style.borderRadius = '5px';
        errorDiv.style.marginTop = '10px';

        setTimeout(function() {
            if (errorDiv) {
                errorDiv.textContent = '';
                errorDiv.style.padding = '0';
            }
        }, 4000);
    } else {
        alert(message);
    }
}

function escapeHtml(text) {
    if (!text) return '';
    const div = document.createElement('div');
    div.textContent = text;
    return div.innerHTML;
}

// Handle page unload
window.addEventListener('beforeunload', function() {
    if (activeUsersInterval) {
        clearInterval(activeUsersInterval);
    }
    if (stompClient && stompClient.connected) {
        stompClient.disconnect();
    }
});

// Handle online/offline events
window.addEventListener('online', function() {
    console.log('Browser is online');
    if (!stompClient || !stompClient.connected) {
        showError('Connection restored. Please rejoin the chat.');
    }
});

window.addEventListener('offline', function() {
    console.log('Browser is offline');
    showError('Network connection lost. Please check your internet.');
});