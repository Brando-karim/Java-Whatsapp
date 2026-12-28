package com.whatsapp.ui.core;

import com.whatsapp.model.ContactInfo;
import com.whatsapp.protocol.ChatProtocol;
import com.whatsapp.protocol.AuthenticationProtocol;
import com.whatsapp.protocol.DataProtocol;
import com.whatsapp.model.AuthenticatedUser;
import com.whatsapp.model.ChatMessageInfo;
import com.whatsapp.model.MessageDeliveryStatus;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.io.IOException;
import java.time.LocalDateTime;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SocketChatBackendTest {

    @Test
    void authenticatesAndKeepsSocketUntilBackendCloses() throws Exception {
        try (AuthServer server = new AuthServer(
                AuthenticationProtocol.encodeSuccess(1, "Alice", "alice@example.com"))) {
            SocketChatBackend backend = new SocketChatBackend("localhost", server.port());
            try {
                assertTrue(backend.login("alice@example.com", "secret"));
                assertEquals("Alice", backend.getCurrentUserName());
                AuthenticatedUser authenticated = backend.getAuthenticatedUser();
                assertEquals(1, authenticated.id());
                assertEquals("alice@example.com", authenticated.email());
                assertFalse(server.exchange.isDone());
            } finally {
                backend.close();
                backend.close();
            }

            AuthExchange exchange = server.exchange.get(2, TimeUnit.SECONDS);
            assertEquals("alice@example.com", exchange.email());
            assertEquals("secret", exchange.password());
            assertTrue(exchange.clientDisconnected());
            awaitSocketThreadsStop();
        }
    }

    @Test
    void rejectsUnknownEmailAndClosesSocket() throws Exception {
        assertRejectedAuthentication(
                "missing@example.com",
                "secret",
                AuthenticationProtocol.encodeError(
                        "UNKNOWN_EMAIL",
                        "Cet email n'est pas enregistré."),
                ChatBackend.LoginStatus.UNKNOWN_EMAIL);
    }

    @Test
    void rejectsIncorrectPasswordAndClosesSocket() throws Exception {
        assertRejectedAuthentication(
                "alice@example.com",
                "wrong",
                AuthenticationProtocol.encodeError(
                        "INCORRECT_PASSWORD",
                        "Mot de passe incorrect."),
                ChatBackend.LoginStatus.INVALID_CREDENTIALS);
    }

    @Test
    void reportsUnavailableServerAsIoFailure() throws Exception {
        int unusedPort;
        try (ServerSocket reservation = new ServerSocket(0)) {
            unusedPort = reservation.getLocalPort();
        }

        try (SocketChatBackend backend = new SocketChatBackend("localhost", unusedPort)) {
            assertThrows(IOException.class,
                    () -> backend.login("alice@example.com", "secret"));
        }
    }

    @Test
    void retrievesServerContactsWithStableIdsAndOnlineStates() throws Exception {
        List<ContactInfo> contacts = List.of(
                new ContactInfo(2, "Bob", true),
                new ContactInfo(3, "Zoë|李\n", false));
        try (ContactsServer server = new ContactsServer(contacts);
             SocketChatBackend backend = new SocketChatBackend("localhost", server.port())) {
            assertTrue(backend.login("alice@example.com", "secret"));
            List<ContactItem> contactItems = backend.getContacts();

            assertEquals(2, contactItems.size());
            assertEquals(2, contactItems.get(0).userId());
            assertEquals("Bob", contactItems.get(0).name());
            assertTrue(contactItems.get(0).online());
            assertEquals(3, contactItems.get(1).userId());
            assertEquals("Zoë|李\n", contactItems.get(1).name());
            assertFalse(contactItems.get(1).online());
            assertTrue(contactItems.stream().noneMatch(contact -> contact.userId() == 1));
            assertTrue(backend.isMessagingEnabled());

            backend.close();
            AuthExchange exchange = server.exchange.get(2, TimeUnit.SECONDS);
            assertTrue(exchange.clientDisconnected());
        }
    }

    @Test
    void emptyContactsResponseReturnsEmptyList() throws Exception {
        try (ContactsServer server = new ContactsServer(List.of());
             SocketChatBackend backend = new SocketChatBackend("localhost", server.port())) {
            assertTrue(backend.login("alice@example.com", "secret"));
            assertTrue(backend.getContacts().isEmpty());
        }
    }

    @Test
    void malformedContactsJsonFailsWithoutLeakingCredentials() throws Exception {
        try (ContactsServer server = new ContactsServer("{");
             SocketChatBackend backend = new SocketChatBackend("localhost", server.port())) {
            assertTrue(backend.login("alice@example.com", "secret"));
            IOException error = assertThrows(IOException.class, backend::getContacts);
            assertTrue(error.getMessage().toLowerCase().contains("malformed"));
            assertFalse(error.getMessage().contains("secret"));
        }
    }

    @Test
    void receivesMessageWhileContactsResponseIsStillPending() throws Exception {
        try (InterleavedServer server = new InterleavedServer();
             SocketChatBackend backend = new SocketChatBackend("localhost", server.port());
             ExecutorService requests = Executors.newSingleThreadExecutor()) {
            BlockingQueue<ChatMessage> incoming = new LinkedBlockingQueue<>();
            backend.setOnMessageReceived(incoming::add);
            assertTrue(backend.login("alice@example.com", "secret"));

            Future<List<ContactItem>> contacts = requests.submit(backend::getContacts);
            ChatMessage event = incoming.poll(2, TimeUnit.SECONDS);
            assertNotNull(event);
            assertEquals(2, event.senderId());
            assertEquals(1, event.recipientId());
            assertEquals("arrived during contacts request", event.text());
            assertFalse(contacts.isDone());

            server.releaseContactsResponse.countDown();
            assertTrue(contacts.get(2, TimeUnit.SECONDS).isEmpty());
            backend.close();
            server.exchange.get(2, TimeUnit.SECONDS);
        }
    }

    @Test
    void closeFailsPendingRequestsAndStopsSocketThreadsWithoutWaitingForServer() throws Exception {
        try (InterleavedServer server = new InterleavedServer();
             SocketChatBackend backend = new SocketChatBackend("localhost", server.port());
             ExecutorService requests = Executors.newSingleThreadExecutor()) {
            BlockingQueue<ChatMessage> incoming = new LinkedBlockingQueue<>();
            backend.setOnMessageReceived(incoming::add);
            assertTrue(backend.login("alice@example.com", "secret"));
            Future<List<ContactItem>> contacts = requests.submit(backend::getContacts);
            assertNotNull(incoming.poll(2, TimeUnit.SECONDS));

            long start = System.nanoTime();
            backend.close();
            long closeMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
            assertTrue(closeMillis < 500, "Backend close should not wait on a network request.");
            java.util.concurrent.ExecutionException failure = assertThrows(
                    java.util.concurrent.ExecutionException.class,
                    () -> contacts.get(2, TimeUnit.SECONDS));
            assertTrue(failure.getCause() instanceof IOException);
            assertFalse(backend.isMessagingEnabled());
            assertNull(backend.getAuthenticatedUser());

            server.releaseContactsResponse.countDown();
            server.exchange.get(2, TimeUnit.SECONDS);
            backend.close();
        }
        awaitSocketThreadsStop();
    }

    @Test
    void unexpectedDisconnectFailsPendingWorkAndAllowsFreshAuthentication() throws Exception {
        try (DisconnectReconnectServer server = new DisconnectReconnectServer();
             SocketChatBackend backend = new SocketChatBackend("localhost", server.port());
             ExecutorService requests = Executors.newSingleThreadExecutor()) {
            BlockingQueue<ChatMessage> incoming = new LinkedBlockingQueue<>();
            CountDownLatch connectionLost = new CountDownLatch(1);
            AtomicInteger connectionLosses = new AtomicInteger();
            backend.setOnMessageReceived(incoming::add);
            backend.setOnConnectionLost(error -> {
                connectionLosses.incrementAndGet();
                connectionLost.countDown();
            });
            assertTrue(backend.login("alice@example.com", "secret"));

            Future<List<ContactItem>> contacts = requests.submit(backend::getContacts);
            ChatMessage deliveredBeforeDisconnect = incoming.poll(2, TimeUnit.SECONDS);
            assertNotNull(deliveredBeforeDisconnect);
            assertEquals("before disconnect", deliveredBeforeDisconnect.text());
            assertTrue(connectionLost.await(2, TimeUnit.SECONDS));
            java.util.concurrent.ExecutionException failure = assertThrows(
                    java.util.concurrent.ExecutionException.class,
                    () -> contacts.get(2, TimeUnit.SECONDS));
            assertTrue(failure.getCause() instanceof IOException);
            assertFalse(backend.isMessagingEnabled());
            assertNull(backend.getAuthenticatedUser());

            assertTrue(backend.login("alice@example.com", "secret"));
            assertEquals(1, backend.getAuthenticatedUser().id());
            assertTrue(backend.isMessagingEnabled());
            backend.close();
            assertTrue(server.secondClientClosed.get(2, TimeUnit.SECONDS));
            assertEquals(1, connectionLosses.get());
        }
        awaitSocketThreadsStop();
    }

    @Test
    void staleDisconnectCleanupCannotFailOrNotifyReplacementSession() throws Exception {
        CountDownLatch oldCleanupPaused = new CountDownLatch(1);
        CountDownLatch resumeOldCleanup = new CountDownLatch(1);
        try (SessionRaceServer server = new SessionRaceServer();
             SocketChatBackend backend = new SocketChatBackend(
                     "localhost",
                     server.port(),
                     () -> {
                         oldCleanupPaused.countDown();
                         try {
                             if (!resumeOldCleanup.await(3, TimeUnit.SECONDS)) {
                                 throw new IllegalStateException(
                                         "Test did not resume old-session cleanup.");
                             }
                         } catch (InterruptedException e) {
                             Thread.currentThread().interrupt();
                             throw new IllegalStateException(e);
                         }
                     });
             ExecutorService requests = Executors.newSingleThreadExecutor()) {
            AtomicInteger oldSessionNotifications = new AtomicInteger();
            AtomicInteger newSessionNotifications = new AtomicInteger();
            backend.setOnConnectionLost(error -> oldSessionNotifications.incrementAndGet());
            assertTrue(backend.login("alice@example.com", "secret"));

            CompletionStage<List<ChatMessage>> oldHistory = backend.getHistory(
                    ContactItem.serverUser(2, "Bob", false));
            assertTrue(server.firstRequestReceived.await(2, TimeUnit.SECONDS));
            assertTrue(oldCleanupPaused.await(2, TimeUnit.SECONDS));

            assertTrue(backend.login("alice@example.com", "secret"));
            backend.setOnConnectionLost(
                    error -> newSessionNotifications.incrementAndGet());
            Future<List<ContactItem>> newContacts =
                    requests.submit(backend::getContacts);
            assertTrue(server.secondRequestReceived.await(2, TimeUnit.SECONDS));

            resumeOldCleanup.countDown();
            assertTrue(newContacts.get(2, TimeUnit.SECONDS).isEmpty());
            java.util.concurrent.ExecutionException oldFailure = assertThrows(
                    java.util.concurrent.ExecutionException.class,
                    () -> oldHistory.toCompletableFuture().get(2, TimeUnit.SECONDS));
            assertTrue(oldFailure.getCause() instanceof IOException);
            assertEquals(1, oldSessionNotifications.get());
            assertEquals(0, newSessionNotifications.get());
            assertTrue(backend.isMessagingEnabled());
            assertEquals(1, backend.getAuthenticatedUser().id());

            backend.close();
            assertTrue(server.secondClientClosed.get(2, TimeUnit.SECONDS));
        } finally {
            resumeOldCleanup.countDown();
        }
        awaitSocketThreadsStop();
    }

    @Test
    void malformedAuthenticationResponseReturnsServerErrorWithoutLeakingCredentials()
            throws Exception {
        try (AuthServer server = new AuthServer("{not-json");
             SocketChatBackend backend = new SocketChatBackend("localhost", server.port())) {
            ChatBackend.LoginResult result =
                    backend.loginWithResult("alice@example.com", "secret");
            assertEquals(ChatBackend.LoginStatus.SERVER_ERROR, result.status());
            assertTrue(result.message().contains("authentication"));
            assertFalse(result.message().contains("secret"));
        }
    }

    private static void assertRejectedAuthentication(
            String email,
            String password,
            String response,
            ChatBackend.LoginStatus expectedStatus) throws Exception {
        try (AuthServer server = new AuthServer(response);
             SocketChatBackend backend = new SocketChatBackend("localhost", server.port())) {
            ChatBackend.LoginResult result =
                    backend.loginWithResult(email, password);
            assertEquals(expectedStatus, result.status());
            assertEquals(null, backend.getAuthenticatedUser());
            AuthExchange exchange = server.exchange.get(2, TimeUnit.SECONDS);
            assertEquals(email, exchange.email());
            assertEquals(password, exchange.password());
            assertTrue(exchange.clientDisconnected());
        }
    }

    private record AuthExchange(String email, String password, boolean clientDisconnected) {
    }

    private static boolean clientClosed(BufferedReader input) throws IOException {
        try {
            String finalCommand = input.readLine();
            return finalCommand == null || "exit".equals(finalCommand);
        } catch (SocketException e) {
            return true;
        }
    }

    private static void awaitSocketThreadsStop() throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (hasSocketThreads() && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        assertFalse(hasSocketThreads(), "Socket reader/writer threads should terminate.");
    }

    private static boolean hasSocketThreads() {
        return Thread.getAllStackTraces().keySet().stream()
                .anyMatch(thread -> thread.isAlive()
                        && ("chat-socket-reader".equals(thread.getName())
                            || "chat-socket-writer".equals(thread.getName())));
    }

    private static final class AuthServer implements AutoCloseable {
        private final ServerSocket serverSocket;
        private final ExecutorService executor = Executors.newSingleThreadExecutor();
        private final Future<AuthExchange> exchange;

        private AuthServer(String authenticationResponse) throws IOException {
            serverSocket = new ServerSocket(0);
            exchange = executor.submit(() -> {
                try (Socket client = serverSocket.accept();
                     BufferedReader input = new BufferedReader(
                             new InputStreamReader(client.getInputStream()));
                     PrintWriter output = new PrintWriter(client.getOutputStream(), true)) {
                    String firstLine = input.readLine();
                    String email;
                    String password;
                    if (firstLine != null && firstLine.trim().startsWith("{")) {
                        AuthenticationProtocol.Request request =
                                AuthenticationProtocol.decodeRequest(firstLine);
                        email = request.email();
                        password = request.password();
                    } else {
                        email = firstLine;
                        password = input.readLine();
                    }
                    output.println(authenticationResponse);
                    boolean disconnected;
                    if (authenticationResponse.startsWith("ERREUR")) {
                        disconnected = input.readLine() == null;
                    } else if (authenticationResponse.startsWith("{")) {
                        if (authenticationResponse.contains("\"type\":\"AUTH_ERROR\"")
                                || authenticationResponse.contains("{not-json")) {
                            disconnected = input.readLine() == null;
                        } else {
                            if (!ChatProtocol.HELLO.equals(input.readLine())) {
                                throw new IOException("Expected chat protocol handshake.");
                            }
                            output.println(ChatProtocol.READY);
                            if (!ChatProtocol.JSON_HELLO.equals(input.readLine())) {
                                throw new IOException("Expected JSON messaging handshake.");
                            }
                            output.println(ChatProtocol.JSON_READY);
                            disconnected = clientClosed(input);
                        }
                    } else {
                        if (!ChatProtocol.HELLO.equals(input.readLine())) {
                            throw new IOException("Expected chat protocol handshake.");
                        }
                        output.println(ChatProtocol.READY);
                        if (!ChatProtocol.JSON_HELLO.equals(input.readLine())) {
                            throw new IOException("Expected JSON messaging handshake.");
                        }
                        output.println(ChatProtocol.JSON_READY);
                        disconnected = clientClosed(input);
                    }
                    return new AuthExchange(email, password, disconnected);
                }
            });
        }

        private int port() {
            return serverSocket.getLocalPort();
        }

        @Override
        public void close() throws Exception {
            serverSocket.close();
            executor.shutdownNow();
        }
    }

    private static final class ContactsServer implements AutoCloseable {
        private final ServerSocket serverSocket;
        private final ExecutorService executor = Executors.newSingleThreadExecutor();
        private final Future<AuthExchange> exchange;

        private final List<ContactInfo> contacts;
        private final String rawResponse;

        private ContactsServer(List<ContactInfo> contacts) throws IOException {
            this.contacts = contacts;
            this.rawResponse = null;
            serverSocket = new ServerSocket(0);
            exchange = createExchange();
        }

        private ContactsServer(String rawResponse) throws IOException {
            this.contacts = List.of();
            this.rawResponse = rawResponse;
            serverSocket = new ServerSocket(0);
            exchange = createExchange();
        }

        private Future<AuthExchange> createExchange() {
            return executor.submit(() -> {
                try (Socket client = serverSocket.accept();
                     BufferedReader input = new BufferedReader(
                             new InputStreamReader(client.getInputStream()));
                     PrintWriter output = new PrintWriter(client.getOutputStream(), true)) {
                    String firstLine = input.readLine();
                    String email;
                    String password;
                    if (firstLine != null && firstLine.trim().startsWith("{")) {
                        AuthenticationProtocol.Request request =
                                AuthenticationProtocol.decodeRequest(firstLine);
                        email = request.email();
                        password = request.password();
                    } else {
                        email = firstLine;
                        password = input.readLine();
                    }
                    output.println(AuthenticationProtocol.encodeSuccess(
                            1, "Alice", email));
                    if (!ChatProtocol.HELLO.equals(input.readLine())) {
                        throw new IOException("Expected chat protocol handshake.");
                    }
                    output.println(ChatProtocol.READY);
                    if (!ChatProtocol.JSON_HELLO.equals(input.readLine())) {
                        throw new IOException("Expected JSON messaging handshake.");
                    }
                    output.println(ChatProtocol.JSON_READY);
                    DataProtocol.Request request = DataProtocol.decodeRequest(input.readLine());
                    if (!(request instanceof DataProtocol.ContactsRequest contactsRequest)) {
                        throw new IOException("Expected contacts request.");
                    }
                    if (rawResponse != null) {
                        output.println(rawResponse);
                    } else {
                        output.println(DataProtocol.encodeContactsBegin(
                                contactsRequest.requestId()));
                        for (ContactInfo contact : contacts) {
                            output.println(DataProtocol.encodeContact(
                                    contactsRequest.requestId(), contact));
                        }
                        output.println(DataProtocol.encodeContactsEnd(
                                contactsRequest.requestId()));
                    }
                    return new AuthExchange(email, password, clientClosed(input));
                }
            });
        }

        private int port() {
            return serverSocket.getLocalPort();
        }

        @Override
        public void close() throws Exception {
            serverSocket.close();
            executor.shutdownNow();
        }
    }

    private static final class InterleavedServer implements AutoCloseable {
        private final ServerSocket serverSocket;
        private final ExecutorService executor = Executors.newSingleThreadExecutor();
        private final CountDownLatch releaseContactsResponse = new CountDownLatch(1);
        private final Future<AuthExchange> exchange;

        private InterleavedServer() throws IOException {
            serverSocket = new ServerSocket(0);
            exchange = executor.submit(() -> {
                try (Socket client = serverSocket.accept();
                     BufferedReader input = new BufferedReader(
                             new InputStreamReader(client.getInputStream()));
                     PrintWriter output = new PrintWriter(client.getOutputStream(), true)) {
                    AuthenticationProtocol.Request auth =
                            AuthenticationProtocol.decodeRequest(input.readLine());
                    output.println(AuthenticationProtocol.encodeSuccess(
                            1, "Alice", auth.email()));
                    if (!ChatProtocol.HELLO.equals(input.readLine())) {
                        throw new IOException("Expected chat protocol handshake.");
                    }
                    output.println(ChatProtocol.READY);
                    if (!ChatProtocol.JSON_HELLO.equals(input.readLine())) {
                        throw new IOException("Expected JSON messaging handshake.");
                    }
                    output.println(ChatProtocol.JSON_READY);

                    DataProtocol.Request request = DataProtocol.decodeRequest(input.readLine());
                    if (!(request instanceof DataProtocol.ContactsRequest contactsRequest)) {
                        throw new IOException("Expected contacts request.");
                    }
                    ChatMessageInfo incoming = new ChatMessageInfo(
                            21,
                            9,
                            2,
                            1,
                            "Bob",
                            "arrived during contacts request",
                            LocalDateTime.of(2026, 12, 19, 12, 0),
                            false,
                            MessageDeliveryStatus.DELIVERED,
                            false);
                    output.println(ChatProtocol.encodeJsonEvent(incoming));
                    if (!releaseContactsResponse.await(2, TimeUnit.SECONDS)) {
                        throw new IOException("Test did not release the contacts response.");
                    }
                    output.println(DataProtocol.encodeContactsBegin(
                            contactsRequest.requestId()));
                    output.println(DataProtocol.encodeContactsEnd(
                            contactsRequest.requestId()));
                    return new AuthExchange(
                            auth.email(), auth.password(), clientClosed(input));
                }
            });
        }

        private int port() {
            return serverSocket.getLocalPort();
        }

        @Override
        public void close() throws Exception {
            releaseContactsResponse.countDown();
            serverSocket.close();
            executor.shutdownNow();
        }
    }

    private static final class DisconnectReconnectServer implements AutoCloseable {
        private final ServerSocket serverSocket;
        private final ExecutorService executor = Executors.newSingleThreadExecutor();
        private final Future<Boolean> secondClientClosed;

        private DisconnectReconnectServer() throws IOException {
            serverSocket = new ServerSocket(0);
            secondClientClosed = executor.submit(() -> {
                try (Socket first = serverSocket.accept();
                     BufferedReader firstInput = new BufferedReader(
                             new InputStreamReader(first.getInputStream()));
                     PrintWriter firstOutput =
                             new PrintWriter(first.getOutputStream(), true)) {
                    authenticate(firstInput, firstOutput);
                    DataProtocol.Request request = DataProtocol.decodeRequest(
                            firstInput.readLine());
                    if (!(request instanceof DataProtocol.ContactsRequest)) {
                        throw new IOException("Expected contacts request.");
                    }
                    ChatMessageInfo message = new ChatMessageInfo(
                            31,
                            10,
                            2,
                            1,
                            "Bob",
                            "before disconnect",
                            LocalDateTime.of(2026, 12, 19, 13, 0),
                            false,
                            MessageDeliveryStatus.DELIVERED,
                            false);
                    firstOutput.println(ChatProtocol.encodeJsonEvent(message));
                }

                try (Socket second = serverSocket.accept();
                     BufferedReader secondInput = new BufferedReader(
                             new InputStreamReader(second.getInputStream()));
                     PrintWriter secondOutput =
                             new PrintWriter(second.getOutputStream(), true)) {
                    authenticate(secondInput, secondOutput);
                    return clientClosed(secondInput);
                }
            });
        }

        private static void authenticate(BufferedReader input, PrintWriter output)
                throws IOException {
            AuthenticationProtocol.Request auth =
                    AuthenticationProtocol.decodeRequest(input.readLine());
            output.println(AuthenticationProtocol.encodeSuccess(
                    1, "Alice", auth.email()));
            if (!ChatProtocol.HELLO.equals(input.readLine())) {
                throw new IOException("Expected chat protocol handshake.");
            }
            output.println(ChatProtocol.READY);
            if (!ChatProtocol.JSON_HELLO.equals(input.readLine())) {
                throw new IOException("Expected JSON messaging handshake.");
            }
            output.println(ChatProtocol.JSON_READY);
        }

        private int port() {
            return serverSocket.getLocalPort();
        }

        @Override
        public void close() throws Exception {
            serverSocket.close();
            executor.shutdownNow();
        }
    }

    private static final class SessionRaceServer implements AutoCloseable {
            private final ServerSocket serverSocket;
            private final ExecutorService executor = Executors.newSingleThreadExecutor();
            private final CountDownLatch firstRequestReceived = new CountDownLatch(1);
            private final CountDownLatch secondRequestReceived = new CountDownLatch(1);
            private final Future<Boolean> secondClientClosed;

            private SessionRaceServer() throws IOException {
                serverSocket = new ServerSocket(0);
                secondClientClosed = executor.submit(() -> {
                    try (Socket first = serverSocket.accept();
                         BufferedReader firstInput = new BufferedReader(
                                 new InputStreamReader(first.getInputStream()));
                         PrintWriter firstOutput =
                                 new PrintWriter(first.getOutputStream(), true)) {
                        DisconnectReconnectServer.authenticate(firstInput, firstOutput);
                        DataProtocol.Request request = DataProtocol.decodeRequest(
                                firstInput.readLine());
                        if (!(request instanceof DataProtocol.HistoryRequest)) {
                            throw new IOException("Expected first-session history request.");
                        }
                        firstRequestReceived.countDown();
                    }

                    try (Socket second = serverSocket.accept();
                         BufferedReader secondInput = new BufferedReader(
                                 new InputStreamReader(second.getInputStream()));
                         PrintWriter secondOutput =
                                 new PrintWriter(second.getOutputStream(), true)) {
                        DisconnectReconnectServer.authenticate(secondInput, secondOutput);
                        DataProtocol.Request request = DataProtocol.decodeRequest(
                                secondInput.readLine());
                        if (!(request instanceof DataProtocol.ContactsRequest contactsRequest)) {
                            throw new IOException("Expected replacement-session contacts request.");
                        }
                        secondRequestReceived.countDown();
                        secondOutput.println(DataProtocol.encodeContactsBegin(
                                contactsRequest.requestId()));
                        secondOutput.println(DataProtocol.encodeContactsEnd(
                                contactsRequest.requestId()));
                        return clientClosed(secondInput);
                    }
                });
            }

            private int port() {
                return serverSocket.getLocalPort();
            }

            @Override
            public void close() throws Exception {
                serverSocket.close();
                executor.shutdownNow();
        }
    }
}
