package com.whatsapp.ui.core;

import com.whatsapp.model.AuthenticatedUser;
import com.whatsapp.model.MessageDeliveryStatus;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/** Fake in-memory backend used to build and test the UI without a server. */
public class MockChatBackend implements ChatBackend {

    private final Map<String, List<ChatMessage>> history = new ConcurrentHashMap<>();
    private final List<ContactItem> contacts = List.of(
            ContactItem.mock("mock:0611221122", "Maryam", true),
            ContactItem.mock("mock:0600112211", "Samira", true),
            ContactItem.mock("mock:0612345678", "Jean", false));
    private volatile Consumer<ChatMessage> listener;
    private String userName = "Moi";
    private AuthenticatedUser authenticatedUser;

    public MockChatBackend() {
        history.computeIfAbsent("mock:0611221122", k -> new CopyOnWriteArrayList<>())
                .add(new ChatMessage("mock:0611221122", "Salut !", LocalDateTime.now().minusMinutes(5), false));
    }

    @Override
    public boolean login(String email, String password) {
        if (email == null || email.isBlank() || password == null || password.isBlank()) {
            return false;
        }
        userName = email;
        authenticatedUser = new AuthenticatedUser(1, email, email);
        return true;
    }

    @Override
    public String getCurrentUserName() {
        return userName;
    }

    @Override
    public AuthenticatedUser getAuthenticatedUser() {
        return authenticatedUser;
    }

    @Override
    public List<ContactItem> getContacts() {
        return contacts;
    }

    @Override
    public CompletionStage<List<ChatMessage>> getHistory(ContactItem contact) {
        if (contact.mockConversationKey() == null) {
            return CompletableFuture.failedFuture(
                    new IllegalArgumentException("Mock backend requires a mock contact."));
        }
        return CompletableFuture.completedFuture(
                new ArrayList<>(history.getOrDefault(contact.mockConversationKey(), List.of())));
    }

    @Override
    public CompletionStage<ChatMessage> sendMessage(ContactItem contact, String text) {
        if (contact.mockConversationKey() == null) {
            return CompletableFuture.failedFuture(
                    new IllegalArgumentException("Mock backend requires a mock contact."));
        }
        String conversationKey = contact.mockConversationKey();
        ChatMessage sent = new ChatMessage(
                conversationKey,
                0,
                0,
                0,
                0,
                text,
                LocalDateTime.now(),
                true,
                false,
                MessageDeliveryStatus.DELIVERED);
        history.computeIfAbsent(conversationKey, k -> new CopyOnWriteArrayList<>()).add(sent);

        // Simulate a reply 1 second later, from a background thread (like the real network).
        Thread replyThread = new Thread(() -> {
            try {
                Thread.sleep(1000);
            } catch (InterruptedException e) {
                return;
            }
            ChatMessage reply = new ChatMessage(
                    conversationKey,
                    0,
                    0,
                    0,
                    0,
                    "Re: " + text,
                    LocalDateTime.now(),
                    false,
                    false,
                    MessageDeliveryStatus.DELIVERED);
            history.computeIfAbsent(conversationKey, k -> new CopyOnWriteArrayList<>()).add(reply);
            Consumer<ChatMessage> l = listener;
            if (l != null) {
                l.accept(reply);
            }
        });
        replyThread.setDaemon(true);
        replyThread.start();
        return CompletableFuture.completedFuture(sent);
    }

    @Override
    public CompletionStage<Void> markRead(ChatMessage message) {
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public void setOnMessageReceived(Consumer<ChatMessage> listener) {
        this.listener = listener;
    }
}
