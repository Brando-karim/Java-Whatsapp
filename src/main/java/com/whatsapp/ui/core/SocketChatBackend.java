package com.whatsapp.ui.core;

import com.whatsapp.model.AuthenticatedUser;
import com.whatsapp.model.ContactInfo;
import com.whatsapp.model.GroupInfo;
import com.whatsapp.model.UserProfile;
import com.whatsapp.model.MessageDeliveryStatus;
import com.whatsapp.network.NetworkConfig;
import com.whatsapp.protocol.AuthenticationProtocol;
import com.whatsapp.protocol.ChatProtocol;
import com.whatsapp.protocol.ContactProtocol;
import com.whatsapp.protocol.DataProtocol;
import com.whatsapp.protocol.Attachment;
import java.io.ByteArrayOutputStream;
import com.whatsapp.protocol.PresenceProtocol;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;

/** Authenticates with the server and owns the socket's single background reader. */
public class SocketChatBackend implements ChatBackend {

    public static final String DEFAULT_HOST = "localhost";
    public static final int DEFAULT_PORT = 5000;
    private static final int CONNECT_TIMEOUT_MILLIS = 5000;
    private static final int AUTHENTICATION_TIMEOUT_MILLIS = 5000;
    private static final int RESPONSE_TIMEOUT_SECONDS = 10;
    private static final int HISTORY_LIMIT = 500;
    private static final String WELCOME_PREFIX = "Bienvenue ";
    private static final String WELCOME_SUFFIX = " !";

    private final String host;
    private final int port;
    private final Runnable afterDisconnectStateCleared;
    private final Object lifecycleLock = new Object();
    private final Object contactsRequestLock = new Object();
    private final Object presenceLock = new Object();
    private final Map<Integer, ContactPresence> presenceStates = new HashMap<>();
    private final ExecutorService writer = Executors.newSingleThreadExecutor(
            runnable -> daemonThread(runnable, "chat-socket-writer"));
    private final ConcurrentMap<String, PendingRequest> pendingRequests =
            new ConcurrentHashMap<>();
    private final Set<Integer> receivedMessageIds = ConcurrentHashMap.newKeySet();

    private Socket socket;
    private BufferedReader input;
    private PrintWriter output;
    private volatile String currentUserName = "Moi";
    private volatile AuthenticatedUser authenticatedUser;
    private volatile Consumer<ChatMessage> messageListener;
    private volatile Consumer<ContactPresence> presenceListener;
    private volatile Consumer<IOException> connectionLostListener;
    private volatile LegacyContactsPending contactsPending;
    private volatile boolean authenticated;
    private volatile boolean closed;
    private long generationSequence;
    private long activeGeneration;

    public SocketChatBackend() {
        this(
                NetworkConfig.readHost(DEFAULT_HOST),
                NetworkConfig.readPort(DEFAULT_PORT),
                () -> {
                });
    }

    public SocketChatBackend(String host, int port) {
        this(host, port, () -> {
        });
    }

    SocketChatBackend(String host, int port, Runnable afterDisconnectStateCleared) {
        if (host == null || host.isBlank()) {
            throw new IllegalArgumentException("Host must not be blank.");
        }
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("Port must be between 1 and 65535.");
        }
        this.host = host;
        this.port = port;
        this.afterDisconnectStateCleared = afterDisconnectStateCleared;
    }

    @Override
    public boolean login(String email, String password) throws IOException {
        return loginWithResult(email, password).status() == LoginStatus.SUCCESS;
    }

    @Override
    public LoginResult loginWithResult(String email, String password) throws IOException {
        if (email == null || email.isBlank() || password == null || password.isBlank()) {
            return LoginResult.failure(
                    LoginStatus.INVALID_CREDENTIALS,
                    "Email or password is missing.");
        }

        return authenticate(email, AuthenticationProtocol.encodeRequest(email, password));
    }

    private volatile String callToken;

    @Override
    public String callToken() { return callToken; }

    @Override
    public LoginResult register(String name, String email, String phone, String password)
            throws IOException {
        String error = AuthenticationProtocol.validationError(name, email, phone, password);
        if (error != null) return LoginResult.failure(LoginStatus.INVALID_CREDENTIALS, error);
        return authenticate(email, AuthenticationProtocol.encodeRegistration(name, email, phone, password));
    }

    private LoginResult authenticate(String email, String command) throws IOException {
        Socket candidate = new Socket();
        synchronized (lifecycleLock) {
            if (closed) {
                throw new IOException("Backend is closed.");
            }
            if (socket != null) {
                throw new IllegalStateException("A login session is already active.");
            }
            socket = candidate;
        }

        BufferedReader candidateInput = null;
        PrintWriter candidateOutput = null;
        boolean keepConnection = false;
        try {
            candidate.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MILLIS);
            candidate.setSoTimeout(AUTHENTICATION_TIMEOUT_MILLIS);
            candidateInput = new BufferedReader(new InputStreamReader(
                    candidate.getInputStream(), StandardCharsets.UTF_8));
            candidateOutput = new PrintWriter(
                    candidate.getOutputStream(), true, StandardCharsets.UTF_8);

            candidateOutput.println(command);
            if (candidateOutput.checkError()) {
                throw new IOException("Could not send authentication details.");
            }

            String response = candidateInput.readLine();
            if (response == null) {
                throw new IOException("Server closed the connection during authentication.");
            }
            if (response.trim().startsWith("{")) {
                AuthenticationProtocol.Response authResponse;
                try {
                    authResponse = AuthenticationProtocol.decodeResponse(response);
                } catch (IOException e) {
                    return LoginResult.failure(
                            LoginStatus.SERVER_ERROR,
                            "Unexpected authentication response.");
                }
                if (authResponse instanceof AuthenticationProtocol.Response.Failure failure) {
                    LoginStatus status = switch (failure.code()) {
                        case "UNKNOWN_EMAIL" -> LoginStatus.UNKNOWN_EMAIL;
                        case "INCORRECT_PASSWORD" -> LoginStatus.INVALID_CREDENTIALS;
                        case "ALREADY_CONNECTED" -> LoginStatus.SERVER_ERROR;
                        default -> LoginStatus.SERVER_ERROR;
                    };
                    return LoginResult.failure(status, failure.message());
                }
                AuthenticationProtocol.Response.Success success =
                        (AuthenticationProtocol.Response.Success) authResponse;
                synchronized (lifecycleLock) {
                    authenticatedUser = new AuthenticatedUser(
                            success.id(), success.name(), success.email());
                    currentUserName = success.name();
                    callToken = success.callToken();
                }
            } else if (response.startsWith("ERREUR")) {
                return LoginResult.failure(
                        LoginStatus.INVALID_CREDENTIALS,
                        "Email or password is incorrect.");
            } else if (response.startsWith("Bienvenue ")) {
                synchronized (lifecycleLock) {
                    currentUserName = extractDisplayName(response, email);
                }
            } else {
                throw new IOException("Malformed authentication response.");
            }

            candidateOutput.println(ChatProtocol.HELLO);
            if (candidateOutput.checkError()) {
                throw new IOException("Could not negotiate chat protocol.");
            }
            String ready = candidateInput.readLine();
            if (!ChatProtocol.READY.equals(ready)) {
                throw new IOException("Server did not accept the chat protocol.");
            }

            candidateOutput.println(ChatProtocol.JSON_HELLO);
            if (candidateOutput.checkError()) {
                throw new IOException("Could not negotiate JSON messaging protocol.");
            }
            String jsonReady = candidateInput.readLine();
            if (!ChatProtocol.JSON_READY.equals(jsonReady)) {
                throw new IOException("Server did not accept JSON messaging protocol.");
            }

            candidate.setSoTimeout(0);
            long generation;
            synchronized (lifecycleLock) {
                if (closed || socket != candidate) {
                    throw new IOException("Backend closed during authentication.");
                }
                input = candidateInput;
                output = candidateOutput;
                authenticated = true;
                generation = ++generationSequence;
                activeGeneration = generation;
                keepConnection = true;
            }
            synchronized (presenceLock) {
                presenceStates.clear();
            }

            BufferedReader readerInput = candidateInput;
            Thread reader = daemonThread(
                    () -> readLoop(candidate, readerInput, generation),
                    "chat-socket-reader");
            reader.start();
            return LoginResult.success(authenticatedUser);
        } finally {
            if (!keepConnection) {
                synchronized (lifecycleLock) {
                    if (socket == candidate) {
                        socket = null;
                        authenticated = false;
                        authenticatedUser = null;
                        callToken = null;
                        currentUserName = "Moi";
                    }
                }
                closeQuietly(candidateInput, candidateOutput, candidate);
            }
        }
    }

    @Override
    public String getCurrentUserName() {
        return currentUserName;
    }

    @Override
    public AuthenticatedUser getAuthenticatedUser() {
        return authenticatedUser;
    }

    @Override
    public List<ContactItem> getContacts() throws IOException {
        return contacts(false);
    }

    @Override
    public List<ContactItem> savedContacts() throws IOException {
        return contacts(true);
    }

    private List<ContactItem> contacts(boolean saved) throws IOException {
        synchronized (contactsRequestLock) {
            ensureAuthenticated();
            String requestId = newRequestId();
            ContactsPending pending = new ContactsPending();
            long generation = registerPending(requestId, pending);
            writeLine(saved ? DataProtocol.encodeSavedContacts(requestId)
                    : DataProtocol.encodeContactsRequest(requestId), generation)
                    .whenComplete((ignored, failure) -> {
                if (failure != null) {
                    failPending(requestId, generation, asIOException(failure));
                }
            });
            try {
                return pending.future.get(RESPONSE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted while waiting for contacts.", e);
            } catch (TimeoutException e) {
                throw new IOException("Timed out waiting for contacts.", e);
            } catch (ExecutionException e) {
                throw asIOException(e.getCause());
            }
        }
    }

    @Override
    public CompletionStage<ContactItem> addContact(int contactId) {
        if (contactId <= 0) {
            return CompletableFuture.failedFuture(
                    new IllegalArgumentException("Contact ID must be positive."));
        }
        String requestId = newRequestId();
        AddContactPending pending = new AddContactPending();
        long generation = registerPending(requestId, pending);
        writeLine(DataProtocol.encodeAddContactRequest(requestId, contactId), generation)
                .whenComplete((ignored, failure) -> {
                    if (failure != null) {
                        failPending(requestId, generation, asIOException(failure));
                    }
                });
        return pending.future;
    }

    @Override
    public CompletionStage<List<GroupInfo>> getGroups() {
        String requestId = newRequestId();
        GroupsPending pending = new GroupsPending();
        long generation = registerPending(requestId, pending);
        writeLine(DataProtocol.encodeGroupsRequest(requestId), generation)
                .whenComplete((ignored, failure) -> {
                    if (failure != null) {
                        failPending(requestId, generation, asIOException(failure));
                    }
                });
        return pending.future;
    }

    @Override
    public CompletionStage<GroupInfo> createGroup(String name, List<Integer> memberIds) {
        String requestId = newRequestId();
        String command;
        try {
            command = DataProtocol.encodeGroupCreateRequest(requestId, name, memberIds);
        } catch (IllegalArgumentException e) {
            return CompletableFuture.failedFuture(e);
        }
        GroupCreatePending pending = new GroupCreatePending(name, memberIds);
        long generation = registerPending(requestId, pending);
        writeLine(command, generation).whenComplete((ignored, failure) -> {
            if (failure != null) {
                failPending(requestId, generation, asIOException(failure));
            }
        });
        return pending.future;
    }

    @Override
    public boolean isMessagingEnabled() {
        return authenticated && !closed;
    }

    @Override
    public CompletionStage<List<ChatMessage>> getHistory(ContactItem contact) {
        if (contact == null || contact.userId() == null) {
            return CompletableFuture.failedFuture(
                    new IllegalArgumentException("Real messaging requires a database user ID."));
        }
        String requestId = newRequestId();
        HistoryPending pending = new HistoryPending(contact.userId());
        long generation = registerPending(requestId, pending);
        writeLine(DataProtocol.encodeHistoryRequest(
                requestId, contact.userId(), HISTORY_LIMIT), generation)
                .whenComplete((ignored, failure) -> {
                    if (failure != null) {
                        failPending(requestId, generation, asIOException(failure));
                    }
                });
        return pending.future;
    }

    @Override
    public CompletionStage<ChatMessage> sendMessage(ContactItem contact, String text) {
        if (contact == null || contact.userId() == null) {
            return CompletableFuture.failedFuture(
                    new IllegalArgumentException("Real messaging requires a database user ID."));
        }
        String requestId = newRequestId();
        SendPending pending = new SendPending(contact.userId(), text);
        long generation = registerPending(requestId, pending);
        String command;
        try {
            command = ChatProtocol.encodeJsonSendRequest(
                    requestId, contact.userId(), text);
        } catch (IllegalArgumentException e) {
            failPending(requestId, generation, new IOException("Invalid message content.", e));
            return pending.future;
        }
        writeLine(command, generation).whenComplete((ignored, failure) -> {
            if (failure != null) {
                failPending(requestId, generation, asIOException(failure));
            }
        });
        return pending.future;
    }

    @Override
    public CompletionStage<Void> markRead(ChatMessage message) {
        if (message == null || message.messageId() <= 0 || message.mine()) {
            return CompletableFuture.completedFuture(null);
        }
        String requestId = newRequestId();
        ReadPending pending = new ReadPending(message.messageId());
        long generation = registerPending(requestId, pending);
        writeLine(ChatProtocol.encodeReadRequest(requestId, message.messageId()), generation)
                .whenComplete((ignored, failure) -> {
                    if (failure != null) {
                        failPending(requestId, generation, asIOException(failure));
                    }
                });
        return pending.future;
    }

    @Override
    public void setOnMessageReceived(Consumer<ChatMessage> listener) {
        messageListener = listener;
    }

    @Override
    public void setOnPresenceChanged(Consumer<ContactPresence> listener) {
        synchronized (presenceLock) {
            presenceListener = listener;
            if (listener != null) {
                presenceStates.values().forEach(
                        presence -> notifyPresenceListener(listener, presence));
            }
        }
    }

    @Override
    public void setOnConnectionLost(Consumer<IOException> listener) {
        connectionLostListener = listener;
    }

    @Override
    public void close() throws IOException {
        Socket activeSocket;
        synchronized (lifecycleLock) {
            if (closed) {
                return;
            }
            closed = true;
            activeSocket = socket;
            authenticated = false;
            socket = null;
            activeGeneration = 0;
            input = null;
            output = null;
            authenticatedUser = null;
            callToken = null;
            currentUserName = "Moi";
        }

        IOException closedFailure = new IOException("Backend is closed.");
        failAllPending(closedFailure);
        LegacyContactsPending contactRequest = contactsPending;
        if (contactRequest != null) {
            contactRequest.future.completeExceptionally(closedFailure);
        }
        writer.shutdownNow();

        IOException closeFailure = null;
        if (activeSocket != null) {
            try {
                activeSocket.close();
            } catch (IOException e) {
                closeFailure = e;
            }
        }
        if (closeFailure != null) {
            throw closeFailure;
        }
    }

    private void readLoop(Socket source, BufferedReader reader, long generation) {
        IOException failure = null;
        ContactFrame contactFrame = null;
        try {
            String line;
            while ((line = reader.readLine()) != null) {
                if (!isCurrentSession(source, generation)) {
                    break;
                }
                if (line.startsWith("FILE_")) {
                    handleFileResponse(line, generation);
                    continue;
                }
                if (PresenceProtocol.isPresenceFrame(line)) {
                    handlePresenceEvent(PresenceProtocol.decode(line), generation);
                    continue;
                }
                if (ChatProtocol.isJsonMessageFrame(line)) {
                    handleJsonMessageFrame(
                            ChatProtocol.decodeJsonServerFrame(line), generation);
                    continue;
                }
                if (DataProtocol.isJsonFrame(line)) {
                    handleDataResponse(DataProtocol.decodeResponse(line), generation);
                    continue;
                }
                if (contactFrame != null || ContactProtocol.BEGIN_MARKER.equals(line)) {
                    if (contactFrame == null) {
                        contactFrame = new ContactFrame();
                    } else if (ContactProtocol.END_MARKER.equals(line)) {
                        completeContacts(contactFrame, generation);
                        contactFrame = null;
                    } else {
                        contactFrame.add(line);
                    }
                    continue;
                }
                if (ContactProtocol.ERROR_MARKER.equals(line)) {
                    LegacyContactsPending request = contactsPending;
                    if (request != null && request.generation == generation) {
                        request.future.completeExceptionally(
                                new IOException("The server could not load contacts."));
                    }
                    continue;
                }
                if (line.startsWith("CHAT_")) {
                    handleChatFrame(ChatProtocol.decodeServerFrame(line), generation);
                }
            }
            failure = new IOException("Server closed the connection.");
        } catch (IOException e) {
            failure = e;
        } finally {
            if (contactFrame != null) {
                LegacyContactsPending request = contactsPending;
                if (request != null && request.generation == generation) {
                    request.future.completeExceptionally(
                            new IOException("Incomplete contacts response."));
                }
            }
            handleDisconnect(source, generation, failure);
        }
    }

    private void handlePresenceEvent(
            PresenceProtocol.ContactPresence event,
            long generation) {
        if (!isCurrentGeneration(generation)) {
            return;
        }
        ContactPresence presence = new ContactPresence(event.userId(), event.online());
        synchronized (presenceLock) {
            presenceStates.put(presence.userId(), presence);
            Consumer<ContactPresence> listener = presenceListener;
            if (listener != null) {
                notifyPresenceListener(listener, presence);
            }
        }
    }

    private static void notifyPresenceListener(
            Consumer<ContactPresence> listener,
            ContactPresence presence) {
        try {
            listener.accept(presence);
        } catch (RuntimeException e) {
            System.err.println("Presence listener failed: " + e.getMessage());
        }
    }

    private void handleJsonMessageFrame(
            ChatProtocol.JsonServerFrame frame,
            long generation)
            throws IOException {
        AuthenticatedUser sessionUser = authenticatedUserFor(generation);
        if (sessionUser == null) {
            return;
        }
        if (frame instanceof ChatProtocol.JsonEvent event) {
            ChatProtocol.JsonMessage message = event.message();
            int currentUserId = sessionUser.id();
            if (message.recipientId() != currentUserId || message.senderId() == currentUserId) {
                throw new IOException("Message event is not addressed to this user.");
            }
            if (rememberMessage(message.messageId())) {
                ChatMessage received = new ChatMessage(
                        userContactKey(message.senderId()),
                        message.senderId(),
                        message.messageId(),
                        message.senderId(),
                        message.recipientId(),
                        message.content(),
                        message.sentAt(),
                        false,
                        message.read(),
                        message.deliveryStatus());
                Consumer<ChatMessage> listener = messageListenerFor(generation);
                if (listener != null) {
                    try {
                        listener.accept(received);
                    } catch (RuntimeException e) {
                        System.err.println("Chat message listener failed: " + e.getMessage());
                    }
                }
            }
            return;
        }
        if (frame instanceof ChatProtocol.JsonAck ack) {
            PendingRequest request = pendingRequest(ack.requestId(), generation);
            if (request == null) {
                return;
            }
            ChatProtocol.JsonMessage message = ack.message();
            int currentUserId = sessionUser.id();
            if (!(request instanceof SendPending send)
                    || send.peerId != message.recipientId()
                    || message.senderId() != currentUserId
                    || !send.content.equals(message.content())) {
                throw new IOException("Unexpected message acknowledgement.");
            }
            if (pendingRequests.remove(ack.requestId(), request)) {
                send.future.complete(new ChatMessage(
                        userContactKey(send.peerId),
                        send.peerId,
                        message.messageId(),
                        message.senderId(),
                        message.recipientId(),
                        message.content(),
                        message.sentAt(),
                        true,
                        message.read(),
                        message.deliveryStatus()));
            }
            return;
        }
        if (frame instanceof ChatProtocol.JsonError error) {
            PendingRequest request = pendingRequest(error.requestId(), generation);
            if (request != null) {
                pendingRequests.remove(error.requestId(), request);
            }
            if (request != null) {
                request.fail(new IOException(error.code() + ": " + error.message()));
            }
            return;
        }
        throw new IOException("Unsupported JSON message response.");
    }

    @Override
    public CompletionStage<UserProfile> getProfile() {
        String id = newRequestId();
        return requestProfile(id, DataProtocol.profileRequest(id));
    }

    @Override
    public CompletionStage<UserProfile> updatePhoto(String thumbnail) {
        String id = newRequestId();
        try {
            return requestProfile(id, DataProtocol.photoRequest(id, thumbnail));
        } catch (IllegalArgumentException e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    private CompletionStage<UserProfile> requestProfile(String id, String command) {
        ProfilePending request = new ProfilePending();
        long generation = registerPending(id, request);
        writeLine(command, generation).whenComplete((ignored, failure) -> {
            if (failure != null) failPending(id, generation, asIOException(failure));
        });
        return request.future;
    }

    private static final class ProfilePending extends PendingRequest {
        final CompletableFuture<UserProfile> future = new CompletableFuture<>();
        CompletableFuture<?> future() { return future; }
        void fail(IOException failure) { future.completeExceptionally(failure); }
    }

    private volatile java.util.function.BiConsumer<Integer, String> avatarListener;

    @Override
    public void onAvatarChanged(java.util.function.BiConsumer<Integer, String> listener) {
        avatarListener = listener;
    }

    @Override
    public void watchAvatar(int userId) {
        long generation;
        synchronized (lifecycleLock) {
            if (!authenticated || closed) return;
            generation = activeGeneration;
        }
        writeLine(DataProtocol.watchAvatar(userId), generation);
    }

    private volatile Consumer<ContactItem> contactListener;
    private volatile Consumer<GroupInfo> groupListener;

    @Override
    public void onContactAdded(Consumer<ContactItem> listener) { contactListener = listener; }

    @Override
    public void onGroupAdded(Consumer<GroupInfo> listener) { groupListener = listener; }

    @Override
    public CompletionStage<List<ChatMessage>> groupChat(int groupId, String text) {
        if (groupId <= 0 || (text != null && !DataProtocol.validGroupContent(text))) {
            return CompletableFuture.failedFuture(new IllegalArgumentException("Invalid group message"));
        }
        String id = newRequestId();
        GroupChatPending request = new GroupChatPending();
        long generation = registerPending(id, request);
        writeLine(DataProtocol.groupChat(id, groupId, text), generation)
                .whenComplete((ignored, failure) -> {
                    if (failure != null) failPending(id, generation, asIOException(failure));
                });
        return request.future;
    }

    private static final class GroupChatPending extends PendingRequest {
        final List<ChatMessage> page = new ArrayList<>();
        final CompletableFuture<List<ChatMessage>> future = new CompletableFuture<>();
        CompletableFuture<?> future() { return future; }
        void fail(IOException failure) { future.completeExceptionally(failure); }
    }

    private static ChatMessage groupMessage(DataProtocol.GroupMessage m, int currentId) {
        boolean mine = m.senderId() == currentId;
        return new ChatMessage("group:" + m.groupId(), 0, m.id(), m.senderId(), 0,
                mine ? m.content() : m.sender() + " · " + m.content(),
                LocalDateTime.parse(m.sentAt()), mine, false, MessageDeliveryStatus.PERSISTED);
    }

    private void handleDataResponse(
            DataProtocol.Response response,
            long generation) throws IOException {
        if (!isCurrentGeneration(generation)) return;
        int me = authenticatedUserIdFor(generation);
        if ("event".equals(response.requestId())) {
            var avatars = avatarListener;
            if (response instanceof DataProtocol.AvatarEvent avatar && avatars != null) {
                avatars.accept(avatar.userId(), avatar.photo());
                return;
            }
            var groups = groupListener;
            var contacts = contactListener;
            var messages = messageListenerFor(generation);
            if (response instanceof DataProtocol.GroupAdded added && groups != null
                    && added.group().members().stream().anyMatch(m -> m.id() == me)) {
                groups.accept(added.group());
            } else if (response instanceof DataProtocol.AddContactOk added && contacts != null) {
                ContactInfo c = added.contact();
                contacts.accept(ContactItem.serverUser(c.id(), c.displayName(), c.online()));
            } else if (response instanceof DataProtocol.GroupMessages batch && messages != null) {
                batch.messages().forEach(m -> messages.accept(groupMessage(m, me)));
            }
            return;
        }
        PendingRequest request = pendingRequest(response.requestId(), generation);
        if (request instanceof ProfilePending pending && response instanceof DataProtocol.ProfileResponse data) {
            if (data.profile().id() != me) throw new IOException("Profile account mismatch");
            pending.future.complete(data.profile());
            return;
        }
        if (request instanceof GroupChatPending chat && response instanceof DataProtocol.GroupMessages batch) {
            batch.messages().forEach(m -> chat.page.add(groupMessage(m, me)));
            if (!batch.more()) chat.future.complete(List.copyOf(chat.page));
            return;
        }
        if (request == null) {
            return;
        }
        if (response instanceof DataProtocol.ErrorResponse error) {
            if (pendingRequests.remove(response.requestId(), request)) {
                request.fail(new IOException(error.code() + ": " + error.message()));
            }
            return;
        }
        if (response instanceof DataProtocol.ContactsBegin) {
            if (!(request instanceof ContactsPending contacts) || contacts.started) {
                throw new IOException("Unexpected contacts response.");
            }
            contacts.started = true;
            return;
        }
        if (response instanceof DataProtocol.ContactItemResponse contactItem) {
            if (!(request instanceof ContactsPending contacts) || !contacts.started) {
                throw new IOException("Unexpected contact record.");
            }
            ContactInfo contact = contactItem.contact();
            int currentUserId = authenticatedUserIdFor(generation);
            if (contact.id() == currentUserId || !contacts.contactIds.add(contact.id())) {
                throw new IOException("Invalid or duplicate contact in response.");
            }
            contacts.contacts.add(ContactItem.serverUser(
                    contact.id(), contact.displayName(), contact.online()));
            return;
        }
        if (response instanceof DataProtocol.ContactsEnd) {
            if (!(request instanceof ContactsPending contacts) || !contacts.started) {
                throw new IOException("Unexpected contacts end frame.");
            }
            if (pendingRequests.remove(response.requestId(), request)) {
                contacts.future.complete(List.copyOf(contacts.contacts));
            }
            return;
        }
        if (response instanceof DataProtocol.AddContactOk added) {
            if (!(request instanceof AddContactPending addPending)) {
                throw new IOException("Unexpected add contact response.");
            }
            ContactInfo contact = added.contact();
            int currentUserId = authenticatedUserIdFor(generation);
            if (contact.id() == currentUserId) {
                throw new IOException("Invalid added contact in response.");
            }
            if (pendingRequests.remove(response.requestId(), request)) {
                addPending.future.complete(ContactItem.serverUser(
                        contact.id(), contact.displayName(), contact.online()));
            }
            return;
        }
        if (response instanceof DataProtocol.GroupsResponse groupsResponse) {
            if (!(request instanceof GroupsPending groupsPending)) {
                throw new IOException("Unexpected groups response.");
            }
            int currentUserId = authenticatedUserIdFor(generation);
            for (GroupInfo group : groupsResponse.groups()) {
                if (group.members().stream().noneMatch(member -> member.id() == currentUserId)) {
                    throw new IOException("Group response does not include the current user.");
                }
            }
            groupsPending.groups.addAll(groupsResponse.groups());
            if (!groupsResponse.more() && pendingRequests.remove(response.requestId(), request)) {
                groupsPending.future.complete(List.copyOf(groupsPending.groups));
            }
            return;
        }
        if (response instanceof DataProtocol.GroupCreated groupCreated) {
            if (!(request instanceof GroupCreatePending groupPending)) {
                throw new IOException("Unexpected group creation response.");
            }
            GroupInfo group = groupCreated.group();
            int currentUserId = authenticatedUserIdFor(generation);
            Set<Integer> receivedMemberIds = group.members().stream()
                    .map(ContactInfo::id)
                    .collect(java.util.stream.Collectors.toSet());
            Set<Integer> expectedMemberIds = new HashSet<>(groupPending.memberIds);
            expectedMemberIds.add(currentUserId);
            if (!group.name().equals(groupPending.name.trim())
                    || !receivedMemberIds.equals(expectedMemberIds)) {
                throw new IOException("Group creation response does not match the request.");
            }
            if (pendingRequests.remove(response.requestId(), request)) {
                groupPending.future.complete(group);
            }
            return;
        }
        if (response instanceof DataProtocol.HistoryBegin historyBegin) {
            if (!(request instanceof HistoryPending history)
                    || history.peerId != historyBegin.contactId()
                    || history.started) {
                throw new IOException("Unexpected history response.");
            }
            history.started = true;
            return;
        }
        if (response instanceof DataProtocol.HistoryItemResponse historyItem) {
            if (!(request instanceof HistoryPending history)
                    || !history.started
                    || history.peerId != historyItem.contactId()) {
                throw new IOException("Unexpected history item.");
            }
            DataProtocol.HistoryMessage message = historyItem.message();
            int currentUserId = authenticatedUserIdFor(generation);
            boolean validParticipants =
                    (message.senderId() == currentUserId
                            && message.recipientId() == history.peerId)
                    || (message.senderId() == history.peerId
                            && message.recipientId() == currentUserId);
            if (!validParticipants || message.id() <= 0
                    || (history.previousTime != null
                            && (message.sentAt().isBefore(history.previousTime)
                                || (message.sentAt().equals(history.previousTime)
                                    && message.id() < history.previousIdAtTime)))) {
                throw new IOException("Invalid or out-of-order history message.");
            }
            history.previousTime = message.sentAt();
            history.previousIdAtTime = message.id();
            history.messages.add(new ChatMessage(
                    userContactKey(history.peerId),
                    history.peerId,
                    message.id(),
                    message.senderId(),
                    message.recipientId(),
                    message.content(),
                    message.sentAt(),
                    message.senderId() == currentUserId,
                    message.read(),
                    message.deliveryStatus()));
            return;
        }
        if (response instanceof DataProtocol.HistoryEnd historyEnd) {
            if (!(request instanceof HistoryPending history)
                    || !history.started
                    || history.peerId != historyEnd.contactId()) {
                throw new IOException("Unexpected history end frame.");
            }
            if (pendingRequests.remove(response.requestId(), request)) {
                history.future.complete(List.copyOf(history.messages));
            }
            return;
        }
        throw new IOException("Unsupported data response.");
    }

    private void completeContacts(ContactFrame frame, long generation) {
        LegacyContactsPending request = contactsPending;
        if (request == null || request.generation != generation) {
            return;
        }
        if (frame.failure != null) {
            request.future.completeExceptionally(
                    new IOException("The server returned malformed contact data.", frame.failure));
        } else {
            request.future.complete(List.copyOf(frame.contacts));
        }
    }

    private void handleChatFrame(ChatProtocol.ServerFrame frame, long generation)
            throws IOException {
        if (!isCurrentGeneration(generation)) {
            return;
        }
        if (frame instanceof ChatProtocol.Event event) {
            if (rememberMessage(event.messageId())) {
                ChatMessage message = new ChatMessage(
                        userContactKey(event.senderId()),
                        event.senderId(),
                        event.messageId(),
                        event.senderId(),
                        event.recipientId(),
                        event.content(),
                        event.sentAt(),
                        false,
                        event.read(),
                        event.deliveryStatus());
                Consumer<ChatMessage> listener = messageListenerFor(generation);
                if (listener != null) {
                    try {
                        listener.accept(message);
                    } catch (RuntimeException e) {
                        System.err.println("Chat message listener failed: " + e.getMessage());
                    }
                }
            }
            return;
        }
        if (frame instanceof ChatProtocol.HistoryBegin begin) {
            PendingRequest request = pendingRequest(begin.requestId(), generation);
            if (request == null) {
                return;
            }
            if (!(request instanceof HistoryPending history)
                    || history.peerId != begin.peerId()
                    || history.started) {
                throw new IOException("Unexpected history response frame.");
            }
            history.started = true;
            return;
        }
        if (frame instanceof ChatProtocol.HistoryItem item) {
            PendingRequest request = pendingRequest(item.requestId(), generation);
            if (request == null) {
                return;
            }
            if (!(request instanceof HistoryPending history)
                    || !history.started
                    || (item.senderId() != history.peerId
                            && item.recipientId() != history.peerId)) {
                throw new IOException("Unexpected history item frame.");
            }
            history.messages.add(new ChatMessage(
                    userContactKey(history.peerId),
                    history.peerId,
                    item.messageId(),
                    item.senderId(),
                    item.recipientId(),
                    item.content(),
                    item.sentAt(),
                    item.senderId() != history.peerId,
                    item.read(),
                    item.deliveryStatus()));
            return;
        }
        if (frame instanceof ChatProtocol.HistoryEnd end) {
            PendingRequest request = pendingRequest(end.requestId(), generation);
            if (request == null) {
                return;
            }
            if (!(request instanceof HistoryPending history) || !history.started) {
                throw new IOException("Unexpected history end frame.");
            }
            pendingRequests.remove(end.requestId(), request);
            history.future.complete(List.copyOf(history.messages));
            return;
        }
        if (frame instanceof ChatProtocol.Ack ack) {
            PendingRequest request = pendingRequest(ack.requestId(), generation);
            if (request == null) {
                return;
            }
            if (!(request instanceof SendPending send)
                    || send.peerId != ack.recipientId()) {
                throw new IOException("Unexpected message acknowledgement.");
            }
            pendingRequests.remove(ack.requestId(), request);
            send.future.complete(new ChatMessage(
                    userContactKey(send.peerId),
                    send.peerId,
                    ack.messageId(),
                    ack.senderId(),
                    ack.recipientId(),
                    send.content,
                    ack.sentAt(),
                    true,
                    false,
                    ack.deliveryStatus()));
            return;
        }
        if (frame instanceof ChatProtocol.ReadAck ack) {
            PendingRequest request = pendingRequest(ack.requestId(), generation);
            if (request == null) {
                return;
            }
            if (!(request instanceof ReadPending read)
                    || read.messageId != ack.messageId()) {
                throw new IOException("Unexpected read acknowledgement.");
            }
            pendingRequests.remove(ack.requestId(), request);
            if (ack.read()) {
                read.future.complete(null);
            } else {
                read.future.completeExceptionally(
                        new IOException("The server could not mark the message as read."));
            }
            return;
        }
        if (frame instanceof ChatProtocol.Error error) {
            PendingRequest request = pendingRequest(error.requestId(), generation);
            if (request != null) {
                pendingRequests.remove(error.requestId(), request);
            }
            if (request == null) {
                return;
            }
            request.fail(new IOException(error.code() + ": " + error.message()));
            return;
        }
        throw new IOException("Unsupported chat response.");
    }

    @Override
    public CompletionStage<ChatMessage> sendFile(int targetId, boolean group, Attachment file, byte[] data) {
        if (targetId <= 0 || data.length != file.size()) {
            return CompletableFuture.failedFuture(new IllegalArgumentException("Invalid attachment"));
        }
        String id = newRequestId();
        String descriptor = file.descriptor();
        PendingRequest request;
        CompletableFuture<ChatMessage> result;
        if (group) {
            var pending = new GroupChatPending();
            request = pending;
            result = pending.future.thenApply(List::getFirst);
        } else {
            var pending = new SendPending(targetId, descriptor);
            request = pending;
            result = pending.future;
        }
        long generation = registerPending(id, request, 120);
        // A single writer job prevents two uploads from mixing on one session.
        write(generation, out -> {
            out.println("FILE_BEGIN|" + id + "|" + data.length);
            for (int offset = 0; offset < data.length; offset += Attachment.CHUNK) {
                if (request.future().isDone() || out.checkError()) return;
                out.println("FILE_PART|" + id + "|" + Attachment.chunk(data, offset));
            }
            if (!request.future().isDone()) {
                out.println("FILE_SEND|" + id + "|" + (group ? "group" : "private")
                        + "|" + targetId + "|" + descriptor);
            }
        }).whenComplete((ignored, failure) -> {
            if (failure != null) failPending(id, generation, asIOException(failure));
        });
        return result;
    }

    private static final class DownloadPending extends PendingRequest {
        final ByteArrayOutputStream data = new ByteArrayOutputStream();
        final int size;
        final CompletableFuture<byte[]> future = new CompletableFuture<>();
        DownloadPending(int size) { this.size = size; }
        CompletableFuture<?> future() { return future; }
        void fail(IOException failure) { future.completeExceptionally(failure); }
    }

    @Override
    public CompletionStage<byte[]> downloadFile(int messageId, int size) {
        if (messageId <= 0 || size < 0 || size > Attachment.MAX_BYTES) {
            return CompletableFuture.failedFuture(new IllegalArgumentException("Invalid download"));
        }
        String id = newRequestId();
        var request = new DownloadPending(size);
        long generation = registerPending(id, request, 120);
        writeLine("FILE_GET|" + id + "|" + messageId, generation).whenComplete((ignored, failure) -> {
            if (failure != null) failPending(id, generation, asIOException(failure));
        });
        return request.future;
    }

    private void handleFileResponse(String line, long generation) {
        String[] p = line.split("[|]", 3);
        if (p.length < 2) return;
        PendingRequest request = pendingRequest(p[1], generation);
        if (request == null) return;
        if (request instanceof DownloadPending download) {
            if ("FILE_DONE".equals(p[0]) && download.size == download.data.size()) {
                download.future.complete(download.data.toByteArray());
                return;
            }
            if ("FILE_DATA".equals(p[0]) && p.length == 3) {
                try {
                    Attachment.append(download.data, p[2], download.size);
                    return;
                } catch (IllegalArgumentException malformed) {
                    // Fail this transfer without disconnecting the chat.
                }
            }
        }
        failPending(p[1], generation, new IOException("Attachment unavailable"));
    }

    private CompletableFuture<Void> writeLine(String line, long generation) {
        return write(generation, out -> out.println(line));
    }

    private CompletableFuture<Void> write(long generation, java.util.function.Consumer<PrintWriter> action) {
        Socket expectedSocket;
        PrintWriter expectedOutput;
        synchronized (lifecycleLock) {
            if (!authenticated || activeGeneration != generation
                    || output == null || socket == null || socket.isClosed()) {
                return CompletableFuture.failedFuture(
                        new IOException("Not connected to the server."));
            }
            expectedSocket = socket;
            expectedOutput = output;
        }
        return CompletableFuture.runAsync(() -> {
            synchronized (lifecycleLock) {
                if (!authenticated || activeGeneration != generation
                        || socket != expectedSocket || output != expectedOutput
                        || expectedSocket.isClosed()) {
                    throw new CompletionException(new IOException("Not connected to the server."));
                }
            }
            action.accept(expectedOutput);
            if (expectedOutput.checkError()) {
                throw new CompletionException(new IOException("Could not send request."));
            }
        }, writer);
    }

    private long registerPending(String requestId, PendingRequest request) {
        return registerPending(requestId, request, RESPONSE_TIMEOUT_SECONDS);
    }

    private long registerPending(String requestId, PendingRequest request, int timeoutSeconds) {
        long generation;
        synchronized (lifecycleLock) {
            if (!authenticated || closed) {
                request.fail(new IOException("Not connected to the server."));
                return -1;
            }
            request.generation = activeGeneration;
            pendingRequests.put(requestId, request);
            generation = activeGeneration;
        }
        request.future().orTimeout(timeoutSeconds, TimeUnit.SECONDS)
                .whenComplete((ignored, failure) ->
                        pendingRequests.remove(requestId, request));
        return generation;
    }

    private PendingRequest pendingRequest(String requestId, long generation) {
        PendingRequest request = pendingRequests.get(requestId);
        return request != null && request.generation == generation ? request : null;
    }

    private void failPending(String requestId, long generation, IOException failure) {
        PendingRequest request = pendingRequest(requestId, generation);
        if (request != null && pendingRequests.remove(requestId, request)) {
            request.fail(failure);
        }
    }

    private void failAllPending(long generation, IOException failure) {
        pendingRequests.forEach((requestId, request) -> {
            if (request.generation == generation
                    && pendingRequests.remove(requestId, request)) {
                request.fail(failure);
            }
        });
    }

    private void failAllPending(IOException failure) {
        pendingRequests.forEach((requestId, request) -> {
            if (pendingRequests.remove(requestId, request)) {
                request.fail(failure);
            }
        });
    }

    private void handleDisconnect(Socket source, long generation, IOException failure) {
        BufferedReader disconnectedInput;
        PrintWriter disconnectedOutput;
        Consumer<IOException> disconnectedListener;
        LegacyContactsPending disconnectedContacts;
        synchronized (lifecycleLock) {
            if (socket != source || activeGeneration != generation || closed) {
                return;
            }
            authenticated = false;
            socket = null;
            activeGeneration = 0;
            disconnectedInput = input;
            disconnectedOutput = output;
            input = null;
            output = null;
            authenticatedUser = null;
            callToken = null;
            currentUserName = "Moi";
            disconnectedListener = connectionLostListener;
            disconnectedContacts = contactsPending != null
                    && contactsPending.generation == generation
                    ? contactsPending
                    : null;
            if (disconnectedContacts != null) {
                contactsPending = null;
            }
        }

        afterDisconnectStateCleared.run();
        IOException disconnectFailure = failure == null
                ? new IOException("Connection to the server was lost.")
                : failure;
        failAllPending(generation, disconnectFailure);
        if (disconnectedContacts != null) {
            disconnectedContacts.future.completeExceptionally(disconnectFailure);
        }
        try {
            source.close();
        } catch (IOException closeFailure) {
            disconnectFailure.addSuppressed(closeFailure);
        }
        if (disconnectedInput != null) {
            try {
                disconnectedInput.close();
            } catch (IOException closeFailure) {
                disconnectFailure.addSuppressed(closeFailure);
            }
        }
        if (disconnectedOutput != null) {
            disconnectedOutput.close();
        }
        if (disconnectedListener != null) {
            try {
                disconnectedListener.accept(disconnectFailure);
            } catch (RuntimeException e) {
                System.err.println("Connection listener failed: " + e.getMessage());
            }
        }
    }

    private boolean isCurrentSession(Socket source, long generation) {
        synchronized (lifecycleLock) {
            return socket == source && activeGeneration == generation
                    && authenticated && !closed;
        }
    }

    private boolean isCurrentGeneration(long generation) {
        synchronized (lifecycleLock) {
            return activeGeneration == generation && authenticated && !closed;
        }
    }

    private AuthenticatedUser authenticatedUserFor(long generation) {
        synchronized (lifecycleLock) {
            return activeGeneration == generation && authenticated && !closed
                    ? authenticatedUser
                    : null;
        }
    }

    private int authenticatedUserIdFor(long generation) {
        AuthenticatedUser user = authenticatedUserFor(generation);
        return user == null ? -1 : user.id();
    }

    private Consumer<ChatMessage> messageListenerFor(long generation) {
        synchronized (lifecycleLock) {
            return activeGeneration == generation && authenticated && !closed
                    ? messageListener
                    : null;
        }
    }

    private void ensureAuthenticated() throws IOException {
        synchronized (lifecycleLock) {
            if (!authenticated || socket == null || closed) {
                throw new IOException("Authenticate before requesting contacts.");
            }
        }
    }

    private boolean rememberMessage(int messageId) {
        if (!receivedMessageIds.add(messageId)) {
            return false;
        }
        if (receivedMessageIds.size() > 2000) {
            receivedMessageIds.clear();
            receivedMessageIds.add(messageId);
        }
        return true;
    }

    private static String newRequestId() {
        return UUID.randomUUID().toString();
    }

    private static String userContactKey(int userId) {
        return "user:" + userId;
    }

    private static IOException asIOException(Throwable failure) {
        Throwable cause = failure;
        while (cause instanceof CompletionException || cause instanceof ExecutionException) {
            if (cause.getCause() == null) {
                break;
            }
            cause = cause.getCause();
        }
        return cause instanceof IOException io
                ? io
                : new IOException("Chat request failed.", cause);
    }

    private static String extractDisplayName(String response, String email) {
        if (response.startsWith(WELCOME_PREFIX) && response.endsWith(WELCOME_SUFFIX)) {
            String displayName = response.substring(
                    WELCOME_PREFIX.length(),
                    response.length() - WELCOME_SUFFIX.length());
            if (!displayName.isBlank()) {
                return displayName;
            }
        }
        return email;
    }

    private static Thread daemonThread(Runnable task, String name) {
        Thread thread = new Thread(task, name);
        thread.setDaemon(true);
        return thread;
    }

    private static void closeQuietly(
            BufferedReader input,
            PrintWriter output,
            Socket socket) {
        if (input != null) {
            try {
                input.close();
            } catch (IOException e) {
                System.err.println("Error closing authentication input: " + e.getMessage());
            }
        }
        if (output != null) {
            output.close();
        }
        try {
            socket.close();
        } catch (IOException e) {
            System.err.println("Error closing authentication socket: " + e.getMessage());
        }
    }

    private abstract static class PendingRequest {
        private long generation;

        abstract CompletableFuture<?> future();

        abstract void fail(IOException failure);
    }

    private static final class SendPending extends PendingRequest {
        private final int peerId;
        private final String content;
        private final CompletableFuture<ChatMessage> future = new CompletableFuture<>();

        private SendPending(int peerId, String content) {
            this.peerId = peerId;
            this.content = content;
        }

        public CompletableFuture<ChatMessage> future() {
            return future;
        }

        public void fail(IOException failure) {
            future.completeExceptionally(failure);
        }
    }

    private static final class AddContactPending extends PendingRequest {
        private final CompletableFuture<ContactItem> future = new CompletableFuture<>();

        public CompletableFuture<ContactItem> future() {
            return future;
        }

        public void fail(IOException failure) {
            future.completeExceptionally(failure);
        }
    }

    private static final class GroupsPending extends PendingRequest {
        private final List<GroupInfo> groups = new ArrayList<>();
        private final CompletableFuture<List<GroupInfo>> future = new CompletableFuture<>();

        public CompletableFuture<List<GroupInfo>> future() {
            return future;
        }

        public void fail(IOException failure) {
            future.completeExceptionally(failure);
        }
    }

    private static final class GroupCreatePending extends PendingRequest {
        private final String name;
        private final List<Integer> memberIds;
        private final CompletableFuture<GroupInfo> future = new CompletableFuture<>();

        private GroupCreatePending(String name, List<Integer> memberIds) {
            this.name = name;
            this.memberIds = List.copyOf(memberIds);
        }

        public CompletableFuture<GroupInfo> future() {
            return future;
        }

        public void fail(IOException failure) {
            future.completeExceptionally(failure);
        }
    }

    private static final class ContactsPending extends PendingRequest {
        private final CompletableFuture<List<ContactItem>> future = new CompletableFuture<>();
        private final List<ContactItem> contacts = new ArrayList<>();
        private final Set<Integer> contactIds = new HashSet<>();
        private boolean started;

        public CompletableFuture<List<ContactItem>> future() {
            return future;
        }

        public void fail(IOException failure) {
            future.completeExceptionally(failure);
        }
    }

    private static final class HistoryPending extends PendingRequest {
        private final int peerId;
        private final CompletableFuture<List<ChatMessage>> future = new CompletableFuture<>();
        private final List<ChatMessage> messages = new ArrayList<>();
        private boolean started;
        private LocalDateTime previousTime;
        private int previousIdAtTime;

        private HistoryPending(int peerId) {
            this.peerId = peerId;
        }

        public CompletableFuture<List<ChatMessage>> future() {
            return future;
        }

        public void fail(IOException failure) {
            future.completeExceptionally(failure);
        }
    }

    private static final class ReadPending extends PendingRequest {
        private final int messageId;
        private final CompletableFuture<Void> future = new CompletableFuture<>();

        private ReadPending(int messageId) {
            this.messageId = messageId;
        }

        public CompletableFuture<Void> future() {
            return future;
        }

        public void fail(IOException failure) {
            future.completeExceptionally(failure);
        }
    }

    private static final class LegacyContactsPending {
        private final long generation;
        private final CompletableFuture<List<ContactItem>> future = new CompletableFuture<>();

        private LegacyContactsPending(long generation) {
            this.generation = generation;
        }
    }

    private static final class ContactFrame {
        private final List<ContactItem> contacts = new ArrayList<>();
        private final Set<Integer> contactIds = new HashSet<>();
        private IOException failure;

        private void add(String line) {
            if (ContactProtocol.ERROR_MARKER.equals(line)) {
                failure = new IOException("The server could not load contacts.");
                return;
            }
            try {
                ContactInfo contact = ContactProtocol.decode(line);
                if (!contactIds.add(contact.id())) {
                    throw new IOException("Duplicate contact ID.");
                }
                contacts.add(ContactItem.serverUser(
                        contact.id(),
                        contact.displayName(),
                        contact.online()));
            } catch (IOException e) {
                if (failure == null) {
                    failure = e;
                }
            }
        }
    }
}
