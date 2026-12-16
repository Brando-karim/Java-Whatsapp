package com.whatsapp.ui.core;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/** Fake in-memory backend used to build and test the UI without a server. */
public class MockChatBackend implements ChatBackend {

    private final Map<String, List<ChatMessage>> history = new ConcurrentHashMap<>();
    private final List<ContactItem> contacts = List.of(
            new ContactItem("0611221122", "Maryam", true),
            new ContactItem("0600112211", "Samira", true),
            new ContactItem("0612345678", "Jean", false));
    private volatile Consumer<ChatMessage> listener;
    private String userName = "Moi";

    public MockChatBackend() {
        history.computeIfAbsent("0611221122", k -> new CopyOnWriteArrayList<>())
                .add(new ChatMessage("0611221122", "Salut !", LocalDateTime.now().minusMinutes(5), false));
    }

    @Override
    public boolean login(String phone, String password) {
        if (phone == null || phone.isBlank() || password == null || password.isBlank()) {
            return false;
        }
        userName = phone;
        return true;
    }

    @Override
    public String getCurrentUserName() {
        return userName;
    }

    @Override
    public List<ContactItem> getContacts() {
        return contacts;
    }

    @Override
    public List<ChatMessage> getHistory(String contactPhone) {
        return new ArrayList<>(history.getOrDefault(contactPhone, List.of()));
    }

    @Override
    public void sendMessage(String contactPhone, String text) {
        ChatMessage sent = new ChatMessage(contactPhone, text, LocalDateTime.now(), true);
        history.computeIfAbsent(contactPhone, k -> new CopyOnWriteArrayList<>()).add(sent);

        // Simulate a reply 1 second later, from a background thread (like the real network).
        Thread replyThread = new Thread(() -> {
            try {
                Thread.sleep(1000);
            } catch (InterruptedException e) {
                return;
            }
            ChatMessage reply = new ChatMessage(contactPhone, "Re: " + text, LocalDateTime.now(), false);
            history.computeIfAbsent(contactPhone, k -> new CopyOnWriteArrayList<>()).add(reply);
            Consumer<ChatMessage> l = listener;
            if (l != null) {
                l.accept(reply);
            }
        });
        replyThread.setDaemon(true);
        replyThread.start();
    }

    @Override
    public void setOnMessageReceived(Consumer<ChatMessage> listener) {
        this.listener = listener;
    }
}
