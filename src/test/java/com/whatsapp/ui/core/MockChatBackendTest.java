package com.whatsapp.ui.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MockChatBackendTest {

    @Test
    void loginRejectsEmptyFields() {
        assertFalse(new MockChatBackend().login("", "secret"));
        assertFalse(new MockChatBackend().login("0611221122", ""));
    }

    @Test
    void loginAcceptsFilledFields() {
        assertTrue(new MockChatBackend().login("0611221122", "secret"));
    }

    @Test
    void sendMessageIsStoredInHistory() {
        MockChatBackend backend = new MockChatBackend();
        int before = backend.getHistory("0600112211").size();
        backend.sendMessage("0600112211", "Bonjour");
        assertEquals(before + 1, backend.getHistory("0600112211").size());
    }
}
