package com.whatsapp.ui.core;

import com.whatsapp.model.AuthenticatedUser;
import com.whatsapp.model.GroupInfo;
import com.whatsapp.model.UserProfile;
import com.whatsapp.protocol.Attachment;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;

/**
 * Contract between the JavaFX screens and the backend.
 * The UI only knows this interface. MockChatBackend provides simulated behavior;
 * SocketChatBackend communicates with the real messaging server.
 */
public interface ChatBackend extends AutoCloseable {

    enum LoginStatus {
        SUCCESS,
        INVALID_CREDENTIALS,
        UNKNOWN_EMAIL,
        SERVER_ERROR
    }

    record LoginResult(LoginStatus status, AuthenticatedUser user, String message) {
        public static LoginResult success(AuthenticatedUser user) {
            return new LoginResult(LoginStatus.SUCCESS, user, null);
        }

        public static LoginResult failure(LoginStatus status, String message) {
            return new LoginResult(status, null, message);
        }
    }

    /**
     * Attempts to log in with an email address and password.
     *
     * @param email the account email address
     * @param password the account password
     * @return true if the login succeeded
     */
    boolean login(String email, String password) throws IOException;

    default LoginResult loginWithResult(String email, String password) throws IOException {
        return login(email, password)
                ? LoginResult.success(getAuthenticatedUser())
                : LoginResult.failure(LoginStatus.INVALID_CREDENTIALS,
                        "Email ou mot de passe incorrect.");
    }

    default LoginResult register(String name, String email, String phone, String password)
            throws IOException {
        throw new IOException("Registration unavailable");
    }

    default String callToken() { return null; }

    String getCurrentUserName();

    default AuthenticatedUser getAuthenticatedUser() {
        return null;
    }

    default CompletionStage<UserProfile> getProfile() {
        return CompletableFuture.failedFuture(new UnsupportedOperationException());
    }

    /** A null thumbnail removes the current photo. */
    default CompletionStage<UserProfile> updatePhoto(String thumbnail) {
        return CompletableFuture.failedFuture(new UnsupportedOperationException());
    }

    List<ContactItem> getContacts() throws IOException;

    default List<ContactItem> savedContacts() throws IOException { return getContacts(); }

    /** Subscribe for this session. A null photo means display initials. */
    default void watchAvatar(int userId) {}
    default void onAvatarChanged(java.util.function.BiConsumer<Integer, String> listener) {}

    default void onContactAdded(Consumer<ContactItem> listener) {}
    default void onGroupAdded(Consumer<GroupInfo> listener) {}

    default CompletionStage<List<ChatMessage>> groupChat(int groupId, String text) {
        return CompletableFuture.failedFuture(new UnsupportedOperationException());
    }

    default CompletionStage<ContactItem> addContact(int contactId) {
        return CompletableFuture.failedFuture(
                new UnsupportedOperationException("L'ajout de contact n'est pas disponible."));
    }

    default CompletionStage<List<GroupInfo>> getGroups() {
        return CompletableFuture.failedFuture(
                new UnsupportedOperationException("Group conversations are not available."));
    }

    default CompletionStage<GroupInfo> createGroup(String name, List<Integer> memberIds) {
        return CompletableFuture.failedFuture(
                new UnsupportedOperationException("Group creation is not available."));
    }

    /** Whether this backend currently provides chat operations. */
    default boolean isMessagingEnabled() {
        return true;
    }

    CompletionStage<List<ChatMessage>> getHistory(ContactItem contact);

    CompletionStage<ChatMessage> sendMessage(ContactItem contact, String text);

    default CompletionStage<ChatMessage> sendFile(int targetId, boolean group, Attachment file, byte[] data) {
        return CompletableFuture.failedFuture(new UnsupportedOperationException());
    }

    default CompletionStage<byte[]> downloadFile(int messageId, int size) {
        return CompletableFuture.failedFuture(new UnsupportedOperationException());
    }

    CompletionStage<Void> markRead(ChatMessage message);

    /**
     * Registers the callback called when a message arrives.
     * WARNING: it may be called from a NON-JavaFX thread. The UI must use Platform.runLater.
     */
    void setOnMessageReceived(Consumer<ChatMessage> listener);

    default void setOnPresenceChanged(Consumer<ContactPresence> listener) {
    }

    default void setOnConnectionLost(Consumer<IOException> listener) {
    }

    @Override
    default void close() throws IOException {
    }
}
