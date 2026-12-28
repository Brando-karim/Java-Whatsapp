package com.whatsapp.model;

import java.util.Base64;

/** Private account details. Photos are square RGB thumbnails, never filesystem paths. */
public record UserProfile(int id, String name, String email, String phone, String photo) {
    // 102400 Base64 characters, leaving space for JSON within the 128 KiB frame limit.
    public static final int SIZE = 160;
    public static final String PREFIX = "rgb160:";

    public static boolean validPhoto(String value) {
        if (value == null || !value.startsWith(PREFIX)
                || value.length() != PREFIX.length() + SIZE * SIZE * 4) return false;
        try {
            return Base64.getDecoder().decode(value.substring(PREFIX.length())).length == SIZE * SIZE * 3;
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }
}
