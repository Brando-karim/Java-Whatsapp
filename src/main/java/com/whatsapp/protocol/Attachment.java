package com.whatsapp.protocol;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/** Only this short descriptor travels in chat events and history. */
public record Attachment(String name, int size, String preview) {
    public static final String PREFIX = "loqui:file:1:";
    public static final int MAX_BYTES = 10 * 1024 * 1024;
    public static final int CHUNK = 48 * 1024;

    public Attachment {
        if (size < 0 || size > MAX_BYTES || name == null || name.isBlank()
                || name.getBytes(StandardCharsets.UTF_8).length > 255
                || name.endsWith(".") || name.endsWith(" ")
                || name.chars().anyMatch(c -> Character.isISOControl(c)
                        || Character.getType(c) == Character.FORMAT || "/\\:*?\"<>|".indexOf(c) >= 0)
                || name.matches("(?i)(CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])([.].*)?")
                || preview == null || preview.length() > 3600) {
            throw new IllegalArgumentException("Invalid attachment");
        }
        Base64.getDecoder().decode(preview);
    }

    public String descriptor() {
        return PREFIX + size + ":" + Base64.getEncoder().encodeToString(
                name.getBytes(StandardCharsets.UTF_8)) + ":" + preview;
    }

    public static Attachment parse(String text) {
        if (!text.startsWith(PREFIX) || text.length() > 4096) return null;
        String[] parts = text.substring(PREFIX.length()).split(":", -1);
        if (parts.length != 3) return null;
        try {
            String name = new String(Base64.getDecoder().decode(parts[1]), StandardCharsets.UTF_8);
            var file = new Attachment(name, Integer.parseInt(parts[0]), parts[2]);
            return file.descriptor().equals(text) ? file : null;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    public static void append(ByteArrayOutputStream data, String encoded, int limit) {
        if (encoded.length() > CHUNK * 4 / 3) throw new IllegalArgumentException();
        byte[] bytes = Base64.getDecoder().decode(encoded);
        if (data.size() + bytes.length > limit) throw new IllegalArgumentException();
        data.writeBytes(bytes);
    }

    public static String chunk(byte[] data, int start) {
        return Base64.getEncoder().encodeToString(java.util.Arrays.copyOfRange(
                data, start, Math.min(data.length, start + CHUNK)));
    }
}
