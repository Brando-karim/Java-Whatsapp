package com.whatsapp.model;

import java.util.List;

/** Safe group metadata exposed to an authenticated client. */
public record GroupInfo(int id, String name, List<ContactInfo> members) {
    public GroupInfo {
        if (id <= 0 || name == null || name.isBlank() || members == null) {
            throw new IllegalArgumentException("Invalid group information.");
        }
        members = List.copyOf(members);
        if (members.isEmpty()) {
            throw new IllegalArgumentException("A group must have at least one member.");
        }
    }
}
