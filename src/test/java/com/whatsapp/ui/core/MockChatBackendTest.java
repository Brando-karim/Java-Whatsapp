package com.whatsapp.ui.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MockChatBackendTest {

    @Test
    void loginRejectsEmptyFields() {
        assertFalse(new MockChatBackend().login("", "secret"));
        assertFalse(new MockChatBackend().login("alice@example.com", ""));
    }

    @Test
    void loginAcceptsFilledFields() {
        assertTrue(new MockChatBackend().login("alice@example.com", "secret"));
    }

    @Test
    void sendMessageIsStoredInHistory() {
        MockChatBackend backend = new MockChatBackend();
        ContactItem contact = backend.getContacts().get(1);
        int before = backend.getHistory(contact).toCompletableFuture().join().size();
        backend.sendMessage(contact, "Bonjour").toCompletableFuture().join();
        assertEquals(
                before + 1,
                backend.getHistory(contact).toCompletableFuture().join().size());
    }
}
