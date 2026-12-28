package com.whatsapp.protocol;

import com.whatsapp.model.ContactInfo;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ContactProtocolTest {

    @Test
    void encodesSpecialNamesAndExplicitOnlineStatusSafely() throws Exception {
        ContactInfo original = new ContactInfo(42, "A|lice\nÉlodie 🟢", true);
        String encoded = ContactProtocol.encode(original);

        assertFalse(encoded.contains(original.displayName()));
        assertFalse(encoded.contains("do-not-send-password"));
        assertEquals(original, ContactProtocol.decode(encoded));
    }

    @Test
    void rejectsMalformedContactRecords() {
        assertThrows(IOException.class, () -> ContactProtocol.decode("OTHER|1|ONLINE|Qm9i"));
        assertThrows(IOException.class, () -> ContactProtocol.decode("CONTACT|x|ONLINE|Qm9i"));
        assertThrows(IOException.class, () -> ContactProtocol.decode("CONTACT|1|MAYBE|Qm9i"));
        assertThrows(IOException.class, () -> ContactProtocol.decode("CONTACT|1|ONLINE|%%%"));
    }
}
