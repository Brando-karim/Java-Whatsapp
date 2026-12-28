package com.whatsapp.protocol;

import com.whatsapp.model.ContactInfo;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/** Line-safe encoding for the additive contacts response. */
public final class ContactProtocol {

    public static final String BEGIN_MARKER = "CONTACTS_BEGIN";
    public static final String END_MARKER = "CONTACTS_END";
    public static final String ERROR_MARKER = "CONTACTS_ERROR";
    private static final String CONTACT_MARKER = "CONTACT";

    private ContactProtocol() {
    }

    public static String encode(ContactInfo contact) {
        String status = contact.online() ? "ONLINE" : "OFFLINE";
        String encodedName = Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(contact.displayName().getBytes(StandardCharsets.UTF_8));
        return CONTACT_MARKER + "|" + contact.id() + "|" + status + "|" + encodedName;
    }

    public static ContactInfo decode(String line) throws IOException {
        String[] parts = line.split("\\|", -1);
        if (parts.length != 4 || !CONTACT_MARKER.equals(parts[0])) {
            throw new IOException("Malformed contact record.");
        }

        int id;
        try {
            id = Integer.parseInt(parts[1]);
        } catch (NumberFormatException e) {
            throw new IOException("Malformed contact ID.", e);
        }
        if (id <= 0) {
            throw new IOException("Contact ID must be positive.");
        }

        boolean online;
        if ("ONLINE".equals(parts[2])) {
            online = true;
        } else if ("OFFLINE".equals(parts[2])) {
            online = false;
        } else {
            throw new IOException("Malformed contact online status.");
        }

        String displayName;
        try {
            byte[] nameBytes = Base64.getUrlDecoder().decode(parts[3]);
            displayName = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(nameBytes))
                    .toString();
        } catch (IllegalArgumentException | CharacterCodingException e) {
            throw new IOException("Malformed contact display name.", e);
        }
        if (displayName.isBlank()) {
            throw new IOException("Contact display name must not be blank.");
        }

        return new ContactInfo(id, displayName, online);
    }
}
