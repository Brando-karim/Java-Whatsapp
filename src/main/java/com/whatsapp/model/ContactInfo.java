package com.whatsapp.model;

/** Safe contact data exposed to authenticated clients. */
public record ContactInfo(int id, String displayName, boolean online) {
}
