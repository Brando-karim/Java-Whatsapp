package com.whatsapp.ui.core;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;

/**
 * Contract between the JavaFX screens and the backend.
 * The UI only knows this interface. MockChatBackend provides simulated behavior;
 * SocketChatBackend communicates with the real messaging server.
 */
public interface ChatBackend extends AutoCloseable {

    /**
     * Attempts to log in with an email address and password.
     *
     * @param email the account email address
     * @param password the account password
     * @return true if the login succeeded
     */
    boolean login(String email, String password) throws IOException;

    String getCurrentUserName();

    List<ContactItem> getContacts() throws IOException;

    /** Whether this backend currently provides chat operations. */
    default boolean isMessagingEnabled() {
        return true;
    }

    CompletionStage<List<ChatMessage>> getHistory(ContactItem contact);

    CompletionStage<ChatMessage> sendMessage(ContactItem contact, String text);

    CompletionStage<Void> markRead(ChatMessage message);

    /**
     * Registers the callback called when a message arrives.
     * WARNING: it may be called from a NON-JavaFX thread. The UI must use Platform.runLater.
     */
    void setOnMessageReceived(Consumer<ChatMessage> listener);

    default void setOnConnectionLost(Consumer<IOException> listener) {
    }

    @Override
    default void close() throws IOException {
    }
}
