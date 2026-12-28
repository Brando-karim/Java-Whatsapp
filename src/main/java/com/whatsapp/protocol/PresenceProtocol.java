package com.whatsapp.protocol;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;

/** JSON presence events for connected desktop clients. */
public final class PresenceProtocol {

    private static final ObjectMapper JSON = new ObjectMapper();

    private PresenceProtocol() {
    }

    public static String encode(int userId, boolean online) {
        if (userId <= 0) {
            throw new IllegalArgumentException("User ID must be positive.");
        }
        ObjectNode frame = JSON.createObjectNode();
        frame.put("type", "PRESENCE");
        frame.put("userId", userId);
        frame.put("online", online);
        try {
            return JSON.writeValueAsString(frame);
        } catch (IOException e) {
            throw new IllegalArgumentException("Could not encode presence event.", e);
        }
    }

    public static boolean isPresenceFrame(String line) {
        return line != null && line.startsWith("{\"type\":\"PRESENCE\"");
    }

    public static ContactPresence decode(String line) throws IOException {
        JsonNode frame;
        try {
            frame = JSON.readTree(line);
        } catch (IOException e) {
            throw new IOException("Malformed presence event.", e);
        }
        if (frame == null || !frame.isObject()
                || !"PRESENCE".equals(text(frame, "type"))) {
            throw new IOException("Malformed presence event.");
        }
        JsonNode id = frame.get("userId");
        JsonNode online = frame.get("online");
        if (id == null || !id.isIntegralNumber()
                || id.longValue() <= 0 || id.longValue() > Integer.MAX_VALUE
                || online == null || !online.isBoolean()) {
            throw new IOException("Malformed presence event.");
        }
        return new ContactPresence(id.intValue(), online.booleanValue());
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value != null && value.isTextual() ? value.textValue() : null;
    }

    public record ContactPresence(int userId, boolean online) {
    }
}
