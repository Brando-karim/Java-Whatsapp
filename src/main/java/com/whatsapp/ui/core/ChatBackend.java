package com.whatsapp.ui.core;

import java.util.List;
import java.util.function.Consumer;

/**
 * Contract between the JavaFX screens and the network layer.
 * The UI only knows this interface. Implementations:
 *  - MockChatBackend (fake data, for developing the UI)
 *  - a real adapter on top of the client network code (later)
 */
public interface ChatBackend {

    /** @return true if the login succeeded. */
    boolean login(String phone, String password);

    String getCurrentUserName();

    List<ContactItem> getContacts();

    List<ChatMessage> getHistory(String contactPhone);

    void sendMessage(String contactPhone, String text);

    /**
     * Registers the callback called when a message arrives.
     * WARNING: it may be called from a NON-JavaFX thread. The UI must use Platform.runLater.
     */
    void setOnMessageReceived(Consumer<ChatMessage> listener);
}
