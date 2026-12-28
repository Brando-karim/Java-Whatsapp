package com.whatsapp.ui.core;

/** A server contact or a mock-only contact used by the local chat demo. */
public record ContactItem(Integer userId, String mockConversationKey, String name, boolean online) {

    public ContactItem {
        if ((userId == null) == (mockConversationKey == null)) {
            throw new IllegalArgumentException(
                    "A contact must have either a database user ID or a mock conversation key.");
        }
        if (userId != null && userId <= 0) {
            throw new IllegalArgumentException("Database user ID must be positive.");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Contact name must not be blank.");
        }
    }

    public static ContactItem serverUser(int userId, String name, boolean online) {
        return new ContactItem(userId, null, name, online);
    }

    public static ContactItem mock(String conversationKey, String name, boolean online) {
        return new ContactItem(null, conversationKey, name, online);
    }
}
