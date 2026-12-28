package com.whatsapp.ui.core;

public record ContactPresence(int userId, boolean online) {

    public ContactPresence {
        if (userId <= 0) {
            throw new IllegalArgumentException("User ID must be positive.");
        }
    }
}
