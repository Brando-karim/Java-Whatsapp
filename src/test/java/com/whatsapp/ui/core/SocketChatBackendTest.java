package com.whatsapp.ui.core;

import com.whatsapp.model.ContactInfo;
import com.whatsapp.protocol.ContactProtocol;
import com.whatsapp.protocol.ChatProtocol;
import com.whatsapp.protocol.AuthenticationProtocol;
import com.whatsapp.model.AuthenticatedUser;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
            }

            AuthExchange exchange = server.exchange.get(2, TimeUnit.SECONDS);
            assertEquals("alice@example.com", exchange.email());
            assertEquals("secret", exchange.password());
            assertTrue(exchange.clientDisconnected());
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
        List<String> rows = List.of(
                ContactProtocol.encode(new ContactInfo(2, "Bob", true)),
                ContactProtocol.encode(new ContactInfo(3, "Zoë|李\n", false)));
        try (ContactsServer server = new ContactsServer(rows);
             SocketChatBackend backend = new SocketChatBackend("localhost", server.port())) {
            assertTrue(backend.login("alice@example.com", "secret"));
            List<ContactItem> contacts = backend.getContacts();

            assertEquals(2, contacts.size());
            assertEquals(2, contacts.get(0).userId());
            assertEquals("Bob", contacts.get(0).name());
            assertTrue(contacts.get(0).online());
            assertEquals(3, contacts.get(1).userId());
            assertEquals("Zoë|李\n", contacts.get(1).name());
            assertFalse(contacts.get(1).online());
            assertTrue(contacts.stream().noneMatch(contact -> contact.userId() == 1));
            assertTrue(backend.isMessagingEnabled());

            backend.close();
            AuthExchange exchange = server.exchange.get(2, TimeUnit.SECONDS);
            assertTrue(exchange.clientDisconnected());
        }
    }

    @Test
    void emptyContactFrameReturnsEmptyList() throws Exception {
        try (ContactsServer server = new ContactsServer(List.of());
             SocketChatBackend backend = new SocketChatBackend("localhost", server.port())) {
            assertTrue(backend.login("alice@example.com", "secret"));
            assertTrue(backend.getContacts().isEmpty());
        }
    }

    @Test
    void malformedContactFrameFailsWithoutLeakingCredentials() throws Exception {
        try (ContactsServer server = new ContactsServer(
                List.of("CONTACT|not-an-id|ONLINE|Qm9i"));
             SocketChatBackend backend = new SocketChatBackend("localhost", server.port())) {
            assertTrue(backend.login("alice@example.com", "secret"));
            IOException error = assertThrows(IOException.class, backend::getContacts);
            assertTrue(error.getMessage().contains("malformed"));
            assertFalse(error.getMessage().contains("secret"));
        }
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
                            disconnected = "exit".equals(input.readLine());
                        }
                    } else {
                        if (!ChatProtocol.HELLO.equals(input.readLine())) {
                            throw new IOException("Expected chat protocol handshake.");
                        }
                        output.println(ChatProtocol.READY);
                        disconnected = "exit".equals(input.readLine());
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

        private ContactsServer(List<String> rows) throws IOException {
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
                    output.println(AuthenticationProtocol.encodeSuccess(
                            1, "Alice", email));
                    if (!ChatProtocol.HELLO.equals(input.readLine())) {
                        throw new IOException("Expected chat protocol handshake.");
                    }
                    output.println(ChatProtocol.READY);
                    if (!"/contacts".equals(input.readLine())) {
                        throw new IOException("Expected /contacts request.");
                    }
                    output.println(ContactProtocol.BEGIN_MARKER);
                    for (String row : rows) {
                        output.println(row);
                    }
                    output.println(ContactProtocol.END_MARKER);
                    return new AuthExchange(email, password, "exit".equals(input.readLine()));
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
