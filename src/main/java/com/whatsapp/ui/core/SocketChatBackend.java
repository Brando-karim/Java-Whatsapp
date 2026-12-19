package com.whatsapp.ui.core;

import com.whatsapp.model.AuthenticatedUser;
import com.whatsapp.model.ContactInfo;
import com.whatsapp.protocol.AuthenticationProtocol;
import com.whatsapp.protocol.ChatProtocol;
import com.whatsapp.protocol.ContactProtocol;
import com.whatsapp.protocol.DataProtocol;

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
import java.util.HashSet;
import java.util.List;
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
    private final Object lifecycleLock = new Object();
    private final Object contactsRequestLock = new Object();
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
    private volatile Consumer<IOException> connectionLostListener;
    private volatile CompletableFuture<List<ContactItem>> contactsPending;
    private volatile boolean authenticated;
    private boolean closed;

    public SocketChatBackend() {
        this(
                System.getProperty("whatsapp.server.host", DEFAULT_HOST),
                Integer.getInteger("whatsapp.server.port", DEFAULT_PORT));
    }

    public SocketChatBackend(String host, int port) {
        if (host == null || host.isBlank()) {
            throw new IllegalArgumentException("Host must not be blank.");
        }
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("Port must be between 1 and 65535.");
        }
        this.host = host;
        this.port = port;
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

            candidateOutput.println(AuthenticationProtocol.encodeRequest(email, password));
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
            synchronized (lifecycleLock) {
                if (closed || socket != candidate) {
                    throw new IOException("Backend closed during authentication.");
                }
                input = candidateInput;
                output = candidateOutput;
                if (authenticatedUser == null) {
                    authenticatedUser = null;
                }
                authenticated = true;
                keepConnection = true;
            }

            BufferedReader readerInput = candidateInput;
            Thread reader = daemonThread(
                    () -> readLoop(candidate, readerInput),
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
        synchronized (contactsRequestLock) {
            ensureAuthenticated();
            String requestId = newRequestId();
            ContactsPending pending = new ContactsPending();
            registerPending(requestId, pending);
            writeLine(DataProtocol.encodeContactsRequest(requestId)).whenComplete((ignored, failure) -> {
                if (failure != null) {
                    failPending(requestId, asIOException(failure));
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
        registerPending(requestId, pending);
        writeLine(DataProtocol.encodeHistoryRequest(
                requestId, contact.userId(), HISTORY_LIMIT))
                .whenComplete((ignored, failure) -> {
                    if (failure != null) {
                        failPending(requestId, asIOException(failure));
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
        registerPending(requestId, pending);
        String command;
        try {
            command = ChatProtocol.encodeJsonSendRequest(
                    requestId, contact.userId(), text);
        } catch (IllegalArgumentException e) {
            failPending(requestId, new IOException("Invalid message content.", e));
            return pending.future;
        }
        writeLine(command).whenComplete((ignored, failure) -> {
            if (failure != null) {
                failPending(requestId, asIOException(failure));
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
        registerPending(requestId, pending);
        writeLine(ChatProtocol.encodeReadRequest(requestId, message.messageId()))
                .whenComplete((ignored, failure) -> {
                    if (failure != null) {
                        failPending(requestId, asIOException(failure));
                    }
                });
        return pending.future;
    }

    @Override
    public void setOnMessageReceived(Consumer<ChatMessage> listener) {
        messageListener = listener;
    }

    @Override
    public void setOnConnectionLost(Consumer<IOException> listener) {
        connectionLostListener = listener;
    }

    @Override
    public void close() throws IOException {
        Socket activeSocket;
        PrintWriter activeOutput;
        boolean wasAuthenticated;
        synchronized (lifecycleLock) {
            if (closed) {
                return;
            }
            closed = true;
            activeSocket = socket;
            activeOutput = output;
            wasAuthenticated = authenticated;
        }

        IOException closeFailure = null;
        if (wasAuthenticated && activeOutput != null) {
            try {
                writer.submit(() -> {
                    activeOutput.println("exit");
                    if (activeOutput.checkError()) {
                        throw new IllegalStateException("Could not send disconnect command.");
                    }
                }).get(300, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                closeFailure = new IOException("Interrupted while closing the connection.", e);
            } catch (Exception e) {
                closeFailure = new IOException("Could not send a graceful disconnect.", e);
            }
        }

        synchronized (lifecycleLock) {
            authenticated = false;
            socket = null;
            input = null;
            output = null;
        }
        if (activeSocket != null) {
            try {
                activeSocket.close();
            } catch (IOException e) {
                if (closeFailure == null) {
                    closeFailure = e;
                } else {
                    closeFailure.addSuppressed(e);
                }
            }
        }

        IOException closedFailure = new IOException("Backend is closed.");
        failAllPending(closedFailure);
        CompletableFuture<List<ContactItem>> contactRequest = contactsPending;
        if (contactRequest != null) {
            contactRequest.completeExceptionally(closedFailure);
        }
        writer.shutdownNow();
        if (closeFailure != null) {
            throw closeFailure;
        }
    }

    private void readLoop(Socket source, BufferedReader reader) {
        IOException failure = null;
        ContactFrame contactFrame = null;
        try {
            String line;
            while ((line = reader.readLine()) != null) {
                if (ChatProtocol.isJsonMessageFrame(line)) {
                    handleJsonMessageFrame(ChatProtocol.decodeJsonServerFrame(line));
                    continue;
                }
                if (DataProtocol.isJsonFrame(line)) {
                    handleDataResponse(DataProtocol.decodeResponse(line));
                    continue;
                }
                if (contactFrame != null || ContactProtocol.BEGIN_MARKER.equals(line)) {
                    if (contactFrame == null) {
                        contactFrame = new ContactFrame();
                    } else if (ContactProtocol.END_MARKER.equals(line)) {
                        completeContacts(contactFrame);
                        contactFrame = null;
                    } else {
                        contactFrame.add(line);
                    }
                    continue;
                }
                if (ContactProtocol.ERROR_MARKER.equals(line)) {
                    CompletableFuture<List<ContactItem>> request = contactsPending;
                    if (request != null) {
                        request.completeExceptionally(
                                new IOException("The server could not load contacts."));
                    }
                    continue;
                }
                if (line.startsWith("CHAT_")) {
                    handleChatFrame(ChatProtocol.decodeServerFrame(line));
                }
            }
            failure = new IOException("Server closed the connection.");
        } catch (IOException e) {
            failure = e;
        } finally {
            if (contactFrame != null) {
                CompletableFuture<List<ContactItem>> request = contactsPending;
                if (request != null) {
                    request.completeExceptionally(
                            new IOException("Incomplete contacts response."));
                }
            }
            handleDisconnect(source, failure);
        }
    }

    private void handleJsonMessageFrame(ChatProtocol.JsonServerFrame frame)
            throws IOException {
        if (frame instanceof ChatProtocol.JsonEvent event) {
            ChatProtocol.JsonMessage message = event.message();
            int currentUserId = authenticatedUser == null ? -1 : authenticatedUser.id();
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
                Consumer<ChatMessage> listener = messageListener;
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
            PendingRequest request = pendingRequests.get(ack.requestId());
            if (request == null) {
                return;
            }
            ChatProtocol.JsonMessage message = ack.message();
            int currentUserId = authenticatedUser == null ? -1 : authenticatedUser.id();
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
            PendingRequest request = pendingRequests.remove(error.requestId());
            if (request != null) {
                request.fail(new IOException(error.code() + ": " + error.message()));
            }
            return;
        }
        throw new IOException("Unsupported JSON message response.");
    }

    private void handleDataResponse(DataProtocol.Response response) throws IOException {
        PendingRequest request = pendingRequests.get(response.requestId());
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
            int currentUserId = authenticatedUser == null ? -1 : authenticatedUser.id();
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
            int currentUserId = authenticatedUser == null ? -1 : authenticatedUser.id();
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

    private void completeContacts(ContactFrame frame) {
        CompletableFuture<List<ContactItem>> request = contactsPending;
        if (request == null) {
            return;
        }
        if (frame.failure != null) {
            request.completeExceptionally(
                    new IOException("The server returned malformed contact data.", frame.failure));
        } else {
            request.complete(List.copyOf(frame.contacts));
        }
    }

    private void handleChatFrame(ChatProtocol.ServerFrame frame) throws IOException {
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
                Consumer<ChatMessage> listener = messageListener;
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
            PendingRequest request = pendingRequests.get(begin.requestId());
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
            PendingRequest request = pendingRequests.get(item.requestId());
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
            PendingRequest request = pendingRequests.get(end.requestId());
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
            PendingRequest request = pendingRequests.get(ack.requestId());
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
            PendingRequest request = pendingRequests.get(ack.requestId());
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
            PendingRequest request = pendingRequests.remove(error.requestId());
            if (request == null) {
                return;
            }
            request.fail(new IOException(error.code() + ": " + error.message()));
            return;
        }
        throw new IOException("Unsupported chat response.");
    }

    private CompletableFuture<Void> writeLine(String line) {
        Socket expectedSocket;
        PrintWriter expectedOutput;
        synchronized (lifecycleLock) {
            if (!authenticated || output == null || socket == null || socket.isClosed()) {
                return CompletableFuture.failedFuture(
                        new IOException("Not connected to the server."));
            }
            expectedSocket = socket;
            expectedOutput = output;
        }
        return CompletableFuture.runAsync(() -> {
            synchronized (lifecycleLock) {
                if (!authenticated || socket != expectedSocket || output != expectedOutput
                        || expectedSocket.isClosed()) {
                    throw new CompletionException(new IOException("Not connected to the server."));
                }
            }
            expectedOutput.println(line);
            if (expectedOutput.checkError()) {
                throw new CompletionException(new IOException("Could not send request."));
            }
        }, writer);
    }

    private void registerPending(String requestId, PendingRequest request) {
        synchronized (lifecycleLock) {
            if (!authenticated || closed) {
                request.fail(new IOException("Not connected to the server."));
                return;
            }
            pendingRequests.put(requestId, request);
        }
        request.future().orTimeout(RESPONSE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .whenComplete((ignored, failure) -> pendingRequests.remove(requestId, request));
    }

    private void failPending(String requestId, IOException failure) {
        PendingRequest request = pendingRequests.remove(requestId);
        if (request != null) {
            request.fail(failure);
        }
    }

    private void failAllPending(IOException failure) {
        pendingRequests.forEach((requestId, request) -> {
            if (pendingRequests.remove(requestId, request)) {
                request.fail(failure);
            }
        });
    }

    private void handleDisconnect(Socket source, IOException failure) {
        boolean notify;
        synchronized (lifecycleLock) {
            notify = socket == source && !closed;
            if (socket == source) {
                authenticated = false;
                socket = null;
                input = null;
                output = null;
            }
        }
        if (!notify) {
            return;
        }
        IOException disconnectFailure = failure == null
                ? new IOException("Connection to the server was lost.")
                : failure;
        failAllPending(disconnectFailure);
        CompletableFuture<List<ContactItem>> contacts = contactsPending;
        if (contacts != null) {
            contacts.completeExceptionally(disconnectFailure);
        }
        try {
            source.close();
        } catch (IOException closeFailure) {
            disconnectFailure.addSuppressed(closeFailure);
        }
        Consumer<IOException> listener = connectionLostListener;
        if (listener != null) {
            try {
                listener.accept(disconnectFailure);
            } catch (RuntimeException e) {
                System.err.println("Connection listener failed: " + e.getMessage());
            }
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

    private interface PendingRequest {
        CompletableFuture<?> future();

        void fail(IOException failure);
    }

    private static final class SendPending implements PendingRequest {
        private final int peerId;
        private final String content;
        private final CompletableFuture<ChatMessage> future = new CompletableFuture<>();

        private SendPending(int peerId, String content) {
            this.peerId = peerId;
            this.content = content;
        }

        @Override
        public CompletableFuture<ChatMessage> future() {
            return future;
        }

        @Override
        public void fail(IOException failure) {
            future.completeExceptionally(failure);
        }
    }

    private static final class ContactsPending implements PendingRequest {
        private final CompletableFuture<List<ContactItem>> future = new CompletableFuture<>();
        private final List<ContactItem> contacts = new ArrayList<>();
        private final Set<Integer> contactIds = new HashSet<>();
        private boolean started;

        @Override
        public CompletableFuture<List<ContactItem>> future() {
            return future;
        }

        @Override
        public void fail(IOException failure) {
            future.completeExceptionally(failure);
        }
    }

    private static final class HistoryPending implements PendingRequest {
        private final int peerId;
        private final CompletableFuture<List<ChatMessage>> future = new CompletableFuture<>();
        private final List<ChatMessage> messages = new ArrayList<>();
        private boolean started;
        private LocalDateTime previousTime;
        private int previousIdAtTime;

        private HistoryPending(int peerId) {
            this.peerId = peerId;
        }

        @Override
        public CompletableFuture<List<ChatMessage>> future() {
            return future;
        }

        @Override
        public void fail(IOException failure) {
            future.completeExceptionally(failure);
        }
    }

    private static final class ReadPending implements PendingRequest {
        private final int messageId;
        private final CompletableFuture<Void> future = new CompletableFuture<>();

        private ReadPending(int messageId) {
            this.messageId = messageId;
        }

        @Override
        public CompletableFuture<Void> future() {
            return future;
        }

        @Override
        public void fail(IOException failure) {
            future.completeExceptionally(failure);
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
