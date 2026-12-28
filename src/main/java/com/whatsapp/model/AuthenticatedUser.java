package com.whatsapp.model;

public record AuthenticatedUser(int id, String name, String email) {
    public AuthenticatedUser {
        if (id <= 0) {
            throw new IllegalArgumentException("Authenticated user ID must be positive.");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Authenticated user name must not be blank.");
        }
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("Authenticated user email must not be blank.");
        }
    }
}
