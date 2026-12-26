package com.whatsapp.server;

import com.whatsapp.DAO.CreationTables;
import com.whatsapp.DAO.DatabaseConnection;
import com.whatsapp.DAO.MessageDAOImpl;
import com.whatsapp.protocol.AuthenticationProtocol;
import com.whatsapp.protocol.ChatProtocol;
import com.whatsapp.protocol.DataProtocol;
import com.whatsapp.DAO.UtilisateurDAOImpl;
import com.whatsapp.model.MessageDeliveryStatus;
import com.whatsapp.model.GroupInfo;
import com.whatsapp.model.StatutUtilisateur;
import com.whatsapp.model.Utilisateur;
import com.whatsapp.ui.core.ChatBackend;
import com.whatsapp.ui.core.ChatMessage;
import com.whatsapp.ui.core.ContactItem;
import com.whatsapp.ui.core.ContactPresence;
import com.whatsapp.ui.core.SocketChatBackend;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ResourceLock(Resources.SYSTEM_PROPERTIES)
class ClientHandlerIntegrationTest {

    @TempDir
    Path tempDir;

    private final List<SocketChatBackend> backends = new CopyOnWriteArrayList<>();
    private String previousDatabasePath;
    private ServerSocket serverSocket;
    private ExecutorService handlers;
    private Thread acceptThread;
    private ClientManager clientManager;
    private Utilisateur alice;
    private Utilisateur bob;
    private int port;

    @BeforeEach
    void startIsolatedServer() throws Exception {
        previousDatabasePath = System.getProperty("whatsapp.database.path");
        System.setProperty(
                "whatsapp.database.path",
                tempDir.resolve("integration.db").toString());
        CreationTables.creerTablesOuLever();

        UtilisateurDAOImpl users = new UtilisateurDAOImpl();
        alice = new Utilisateur(
                0, "Alice", "alice@example.test", "alice-test-secret",
                StatutUtilisateur.DECONNECTE);
        bob = new Utilisateur(
                0, "Bob", "bob@example.test", "bob-test-secret",
                StatutUtilisateur.DECONNECTE);
        users.ajouter(alice);
        users.ajouter(bob);
        assertTrue(alice.getId() > 0);
        assertTrue(bob.getId() > 0);

        serverSocket = new ServerSocket(0);
        port = serverSocket.getLocalPort();
        clientManager = new ClientManager();
        handlers = Executors.newCachedThreadPool();
        acceptThread = new Thread(() -> {
            while (!serverSocket.isClosed()) {
                try {
                    Socket socket = serverSocket.accept();
                    handlers.execute(new ClientHandler(socket, clientManager));
                } catch (IOException e) {
                    if (!serverSocket.isClosed()) {
                        throw new RuntimeException(e);
                    }
                }
            }
        }, "test-chat-acceptor");
        acceptThread.setDaemon(true);
        acceptThread.start();
    }

    @AfterEach
    void stopIsolatedServer() throws Exception {
        for (SocketChatBackend backend : backends) {
            backend.close();
        }
        if (serverSocket != null) {
            serverSocket.close();
        }
        if (handlers != null) {
            handlers.shutdownNow();
            handlers.awaitTermination(2, TimeUnit.SECONDS);
        }
        if (previousDatabasePath == null) {
            System.clearProperty("whatsapp.database.path");
        } else {
            System.setProperty("whatsapp.database.path", previousDatabasePath);
        }
    }

    @Test
    void jsonAuthenticationDistinguishesUnknownAndIncorrectCredentials() throws Exception {
        try (Socket unknownSocket = new Socket("localhost", port);
             var unknownInput = new java.io.BufferedReader(
                     new java.io.InputStreamReader(unknownSocket.getInputStream()));
             var unknownOutput = new java.io.PrintWriter(
                     unknownSocket.getOutputStream(), true)) {
            unknownOutput.println(AuthenticationProtocol.encodeRequest(
                    "missing@example.test", "not-the-password"));
            AuthenticationProtocol.Response unknownResponse =
                    AuthenticationProtocol.decodeResponse(unknownInput.readLine());
            AuthenticationProtocol.Response.Failure unknown =
                    (AuthenticationProtocol.Response.Failure) unknownResponse;
            assertEquals("UNKNOWN_EMAIL", unknown.code());
            assertFalse(unknown.message().contains("not-the-password"));
        }

        try (Socket passwordSocket = new Socket("localhost", port);
             var passwordInput = new java.io.BufferedReader(
                     new java.io.InputStreamReader(passwordSocket.getInputStream()));
             var passwordOutput = new java.io.PrintWriter(
                     passwordSocket.getOutputStream(), true)) {
            passwordOutput.println(AuthenticationProtocol.encodeRequest(
                    alice.getEmail(), "wrong-password"));
            AuthenticationProtocol.Response passwordResponse =
                    AuthenticationProtocol.decodeResponse(passwordInput.readLine());
            AuthenticationProtocol.Response.Failure password =
                    (AuthenticationProtocol.Response.Failure) passwordResponse;
            assertEquals("INCORRECT_PASSWORD", password.code());
            assertFalse(password.message().contains("wrong-password"));
        }
    }

    @Test
    void addContactRequestValidatesAndPersistsDirectedRelationship() throws Exception {
        try (Socket socket = new Socket("localhost", port);
             var input = new java.io.BufferedReader(
                     new java.io.InputStreamReader(socket.getInputStream()));
             var output = new java.io.PrintWriter(
                     socket.getOutputStream(), true)) {
            output.println(AuthenticationProtocol.encodeRequest(
                    alice.getEmail(), alice.getMotdepasse()));
            AuthenticationProtocol.Response authentication =
                    AuthenticationProtocol.decodeResponse(input.readLine());
            assertInstanceOf(
                    AuthenticationProtocol.Response.Success.class, authentication);

            output.println(ChatProtocol.HELLO);
            assertEquals(ChatProtocol.READY, input.readLine());
            output.println(ChatProtocol.JSON_HELLO);
            assertEquals(ChatProtocol.JSON_READY, input.readLine());

            output.println(DataProtocol.encodeAddContactRequest("add-1", bob.getId()));
            DataProtocol.Response added =
                    DataProtocol.decodeResponse(input.readLine());
            DataProtocol.AddContactOk addedContact =
                    assertInstanceOf(DataProtocol.AddContactOk.class, added);
            assertEquals(bob.getId(), addedContact.contact().id());
            assertEquals("Bob", addedContact.contact().displayName());
            assertFalse(addedContact.contact().online());
            assertTrue(new UtilisateurDAOImpl().estContact(
                    alice.getId(), bob.getId()));

            output.println(DataProtocol.encodeAddContactRequest("add-2", bob.getId()));
            DataProtocol.ErrorResponse duplicate =
                    assertInstanceOf(
                            DataProtocol.ErrorResponse.class,
                            DataProtocol.decodeResponse(input.readLine()));
            assertEquals("ALREADY_CONTACT", duplicate.code());

            output.println(DataProtocol.encodeAddContactRequest("add-3", 999_999));
            DataProtocol.ErrorResponse missing =
                    assertInstanceOf(
                            DataProtocol.ErrorResponse.class,
                            DataProtocol.decodeResponse(input.readLine()));
            assertEquals("INVALID_CONTACT", missing.code());
        }
    }

    @Test
    void createsAndListsServerOwnedGroupsForEveryMember() throws Exception {
        UtilisateurDAOImpl users = new UtilisateurDAOImpl();
        assertTrue(users.ajouterContact(alice.getId(), bob.getId()));
        SocketChatBackend aliceBackend = login(alice);
        SocketChatBackend bobBackend = login(bob);

        GroupInfo created = aliceBackend.createGroup(
                        "Weekend crew", List.of(bob.getId()))
                .toCompletableFuture().get(3, TimeUnit.SECONDS);

        assertEquals("Weekend crew", created.name());
        assertEquals(2, created.members().size());
        assertTrue(created.members().stream().allMatch(member -> member.online()));
        assertEquals(created.id(),
                aliceBackend.getGroups().toCompletableFuture().get(3, TimeUnit.SECONDS)
                        .getFirst().id());
        assertEquals(created.id(),
                bobBackend.getGroups().toCompletableFuture().get(3, TimeUnit.SECONDS)
                        .getFirst().id());
    }

    @Test
    void twoUsersExchangeMessagesAndReadPersistedOfflineHistory() throws Exception {
        SocketChatBackend aliceBackend = login(alice);
        SocketChatBackend bobBackend = login(bob);
        BlockingQueue<ChatMessage> aliceIncoming = new LinkedBlockingQueue<>();
        BlockingQueue<ChatMessage> bobIncoming = new LinkedBlockingQueue<>();
        aliceBackend.setOnMessageReceived(aliceIncoming::add);
        bobBackend.setOnMessageReceived(bobIncoming::add);

        ContactItem bobContact = onlyContact(aliceBackend, bob.getId(), "Bob", true);
        ContactItem aliceContact = onlyContact(bobBackend, alice.getId(), "Alice", true);

        ChatMessage firstAck = aliceBackend.sendMessage(bobContact, "hello Bob")
                .toCompletableFuture().get(3, TimeUnit.SECONDS);
        ChatMessage firstDelivery = bobIncoming.poll(3, TimeUnit.SECONDS);
        assertNotNull(firstDelivery);
        assertEquals(firstAck.messageId(), firstDelivery.messageId());
        assertEquals(alice.getId(), firstDelivery.senderId());
        assertEquals(bob.getId(), firstDelivery.recipientId());
        assertEquals("hello Bob", firstDelivery.text());
        assertEquals(MessageDeliveryStatus.DELIVERED, firstAck.deliveryStatus());

        ChatMessage replyAck = bobBackend.sendMessage(aliceContact, "hello Alice")
                .toCompletableFuture().get(3, TimeUnit.SECONDS);
        ChatMessage reply = aliceIncoming.poll(3, TimeUnit.SECONDS);
        assertNotNull(reply);
        assertEquals(replyAck.messageId(), reply.messageId());
        assertEquals(bob.getId(), reply.senderId());
        assertEquals("hello Alice", reply.text());

        List<ChatMessage> bobHistory = bobBackend.getHistory(aliceContact)
                .toCompletableFuture().get(3, TimeUnit.SECONDS);
        assertEquals(List.of("hello Bob", "hello Alice"),
                bobHistory.stream().map(ChatMessage::text).toList());
        assertTrue(bobHistory.getFirst().read());
        assertFalse(bobHistory.getLast().read());

        aliceBackend.getHistory(bobContact).toCompletableFuture().get(3, TimeUnit.SECONDS);
        assertTrue(bobBackend.getHistory(aliceContact)
                .toCompletableFuture().get(3, TimeUnit.SECONDS).getLast().read());

        for (int i = 0; i < 10; i++) {
            String text = "rapid-" + i;
            aliceBackend.sendMessage(bobContact, text)
                    .toCompletableFuture().get(3, TimeUnit.SECONDS);
        }
        List<String> rapidMessages = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            ChatMessage received = bobIncoming.poll(3, TimeUnit.SECONDS);
            assertNotNull(received);
            rapidMessages.add(received.text());
        }
        assertEquals(
                java.util.stream.IntStream.range(0, 10)
                        .mapToObj(index -> "rapid-" + index)
                        .toList(),
                rapidMessages);

        bobBackend.close();
        assertTrue(waitForDisconnect(bob.getId()));
        assertFalse(onlyContact(aliceBackend, bob.getId(), "Bob", false).online());
        ChatMessage offlineAck = aliceBackend.sendMessage(bobContact, "while offline")
                .toCompletableFuture().get(3, TimeUnit.SECONDS);
        assertEquals(MessageDeliveryStatus.PERSISTED, offlineAck.deliveryStatus());
        assertEquals(1, count("SELECT COUNT(*) FROM private_conversation_pair"));

        bobBackend = login(bob);
        bobBackend.setOnMessageReceived(bobIncoming::add);
        onlyContact(aliceBackend, bob.getId(), "Bob", true);
        ContactItem aliceAfterReconnect = onlyContact(
                bobBackend, alice.getId(), "Alice", true);
        List<ChatMessage> reopened = bobBackend.getHistory(aliceAfterReconnect)
                .toCompletableFuture().get(3, TimeUnit.SECONDS);
        assertEquals("while offline", reopened.getLast().text());
        assertEquals(MessageDeliveryStatus.DELIVERED, reopened.getLast().deliveryStatus());
        assertEquals(1, count("SELECT COUNT(*) FROM conversation"));
        assertEquals(13, count("SELECT COUNT(*) FROM message"));
    }

    @Test
    void simultaneousLoginsBothSeeTheOtherUserOnline() throws Exception {
        try (ExecutorService logins = Executors.newFixedThreadPool(2)) {
            Future<SocketChatBackend> aliceLogin = logins.submit(() -> login(alice));
            Future<SocketChatBackend> bobLogin = logins.submit(() -> login(bob));

            SocketChatBackend aliceBackend = aliceLogin.get(3, TimeUnit.SECONDS);
            SocketChatBackend bobBackend = bobLogin.get(3, TimeUnit.SECONDS);

            assertTrue(onlyContact(aliceBackend, bob.getId(), "Bob", true).online());
            assertTrue(onlyContact(bobBackend, alice.getId(), "Alice", true).online());
        }
    }

    @Test
    void contactPresenceUpdatesWhenAnotherUserConnectsAndDisconnects() throws Exception {
        SocketChatBackend aliceBackend = login(alice);
        BlockingQueue<ContactPresence> presenceEvents = new LinkedBlockingQueue<>();
        aliceBackend.setOnPresenceChanged(presenceEvents::add);

        assertFalse(onlyContact(aliceBackend, bob.getId(), "Bob", false).online());

        SocketChatBackend bobBackend = login(bob);
        ContactPresence connected = presenceEvents.poll(2, TimeUnit.SECONDS);
        assertNotNull(connected);
        assertEquals(new ContactPresence(bob.getId(), true), connected);

        bobBackend.close();
        assertTrue(waitForDisconnect(bob.getId()));
        ContactPresence disconnected = presenceEvents.poll(2, TimeUnit.SECONDS);
        assertNotNull(disconnected);
        assertEquals(new ContactPresence(bob.getId(), false), disconnected);

        SocketChatBackend reconnectedBob = login(bob);
        ContactPresence reconnected = presenceEvents.poll(2, TimeUnit.SECONDS);
        assertNotNull(reconnected);
        assertEquals(new ContactPresence(bob.getId(), true), reconnected);
    }

    @Test
    void presenceReceivedBeforeUiListenerRegistrationIsReplayed() throws Exception {
        SocketChatBackend aliceBackend = login(alice);
        SocketChatBackend bobBackend = login(bob);

        BlockingQueue<ContactPresence> presenceEvents = new LinkedBlockingQueue<>();
        aliceBackend.setOnPresenceChanged(presenceEvents::add);

        assertEquals(new ContactPresence(bob.getId(), true),
                presenceEvents.poll(2, TimeUnit.SECONDS));

        bobBackend.close();
        assertTrue(waitForDisconnect(bob.getId()));
        assertEquals(new ContactPresence(bob.getId(), false),
                presenceEvents.poll(2, TimeUnit.SECONDS));
    }

    @Test
    void reconnectPresenceCannotBeOverwrittenByStaleDisconnectNotification()
            throws Exception {
        PausingRemovalClientManager pausingManager =
                new PausingRemovalClientManager(bob.getId());
        clientManager = pausingManager;

        SocketChatBackend aliceBackend = login(alice);
        BlockingQueue<ContactPresence> presenceEvents = new LinkedBlockingQueue<>();
        aliceBackend.setOnPresenceChanged(presenceEvents::add);

        SocketChatBackend oldBobSession = login(bob);
        assertEquals(new ContactPresence(bob.getId(), true),
                presenceEvents.poll(2, TimeUnit.SECONDS));

        oldBobSession.close();
        assertTrue(pausingManager.removalPaused.await(2, TimeUnit.SECONDS));
        SocketChatBackend newBobSession = login(bob);
        pausingManager.allowRemovalReturn.countDown();

        assertEquals(new ContactPresence(bob.getId(), false),
                presenceEvents.poll(2, TimeUnit.SECONDS));
        assertEquals(new ContactPresence(bob.getId(), true),
                presenceEvents.poll(2, TimeUnit.SECONDS));
        assertTrue(clientManager.isConnected(bob.getId()));
        assertEquals(StatutUtilisateur.CONNECTE,
                new UtilisateurDAOImpl().rechercher(bob.getId()).getStatut());

        newBobSession.close();
        assertTrue(waitForDisconnect(bob.getId()));
    }

    @Test
    void duplicateLoginDoesNotChangeTheActiveUsersPresence() throws Exception {
        SocketChatBackend aliceBackend = login(alice);
        SocketChatBackend duplicate = new SocketChatBackend("localhost", port);
        backends.add(duplicate);

        ChatBackend.LoginResult result =
                duplicate.loginWithResult(alice.getEmail(), alice.getMotdepasse());

        assertEquals(ChatBackend.LoginStatus.SERVER_ERROR, result.status());
        assertTrue(clientManager.isConnected(alice.getId()));
        assertEquals(StatutUtilisateur.CONNECTE,
                new UtilisateurDAOImpl().rechercher(alice.getId()).getStatut());
        aliceBackend.close();
        assertTrue(waitForDisconnect(alice.getId()));
    }

    @Test
    void privateMessagesReachOnlyTheIntendedConnectedRecipient() throws Exception {
        Utilisateur charlie = new Utilisateur(
                0, "Charlie", "charlie@example.test", "charlie-test-secret",
                StatutUtilisateur.DECONNECTE);
        new UtilisateurDAOImpl().ajouter(charlie);

        SocketChatBackend aliceBackend = login(alice);
        SocketChatBackend bobBackend = login(bob);
        SocketChatBackend charlieBackend = login(charlie);
        BlockingQueue<ChatMessage> bobIncoming = new LinkedBlockingQueue<>();
        BlockingQueue<ChatMessage> charlieIncoming = new LinkedBlockingQueue<>();
        bobBackend.setOnMessageReceived(bobIncoming::add);
        charlieBackend.setOnMessageReceived(charlieIncoming::add);

        ContactItem bobContact = ContactItem.serverUser(bob.getId(), "Bob", true);
        ChatMessage acknowledgement = aliceBackend.sendMessage(
                        bobContact, "private to Bob")
                .toCompletableFuture().get(3, TimeUnit.SECONDS);

        ChatMessage received = bobIncoming.poll(3, TimeUnit.SECONDS);
        assertNotNull(received);
        assertEquals(acknowledgement.messageId(), received.messageId());
        assertEquals(alice.getId(), received.senderId());
        assertEquals(bob.getId(), received.recipientId());
        assertEquals("private to Bob", received.text());
        assertEquals(MessageDeliveryStatus.DELIVERED, acknowledgement.deliveryStatus());
        assertNull(charlieIncoming.poll(200, TimeUnit.MILLISECONDS));
        assertEquals(1, count("SELECT COUNT(*) FROM message"));
    }

    @Test
    void blankMessagesAndUnknownRecipientsAreRejectedWithoutPersistence() throws Exception {
        SocketChatBackend aliceBackend = login(alice);
        ContactItem bobContact = ContactItem.serverUser(bob.getId(), "Bob", false);

        java.util.concurrent.ExecutionException blankError = assertThrows(
                java.util.concurrent.ExecutionException.class,
                () -> aliceBackend.sendMessage(bobContact, " \n ")
                        .toCompletableFuture().get(3, TimeUnit.SECONDS));
        assertTrue(blankError.getCause().getMessage().contains("Invalid message content"));

        ContactItem unknownRecipient = ContactItem.serverUser(999_999, "Missing", false);
        java.util.concurrent.ExecutionException recipientError = assertThrows(
                java.util.concurrent.ExecutionException.class,
                () -> aliceBackend.sendMessage(unknownRecipient, "must not persist")
                        .toCompletableFuture().get(3, TimeUnit.SECONDS));
        assertTrue(recipientError.getCause().getMessage().contains("INVALID_RECIPIENT"));
        assertEquals(0, count("SELECT COUNT(*) FROM message"));
    }

    @Test
    void persistenceFailureDoesNotAcknowledgeOrDeliver() throws Exception {
        SocketChatBackend aliceBackend = login(alice);
        SocketChatBackend bobBackend = login(bob);
        BlockingQueue<ChatMessage> bobIncoming = new LinkedBlockingQueue<>();
        bobBackend.setOnMessageReceived(bobIncoming::add);
        ContactItem bobContact = ContactItem.serverUser(bob.getId(), "Bob", true);

        try (Connection connection = DatabaseConnection.seConnecter();
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE TRIGGER fail_step6_insert "
                    + "BEFORE INSERT ON message "
                    + "BEGIN SELECT RAISE(ABORT, 'forced persistence failure'); END");
        }

        java.util.concurrent.ExecutionException error = assertThrows(
                java.util.concurrent.ExecutionException.class,
                () -> aliceBackend.sendMessage(bobContact, "must not be delivered")
                        .toCompletableFuture().get(3, TimeUnit.SECONDS));

        assertTrue(error.getCause().getMessage().contains("MESSAGE_NOT_SAVED"));
        assertNull(bobIncoming.poll(200, TimeUnit.MILLISECONDS));
        assertEquals(0, count("SELECT COUNT(*) FROM message"));
    }

    @Test
    void deliveryAcknowledgementStaysPersistedWhenDatabaseStatusUpdateFails() throws Exception {
        SocketChatBackend aliceBackend = login(alice);
        SocketChatBackend bobBackend = login(bob);
        ContactItem bobContact = onlyContact(aliceBackend, bob.getId(), "Bob", true);

        try (Connection connection = DatabaseConnection.seConnecter();
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE TRIGGER fail_step32_delivery "
                    + "BEFORE UPDATE OF delivery_status ON message "
                    + "BEGIN SELECT RAISE(ABORT, 'forced delivery failure'); END");
        }

        ChatMessage acknowledgement = aliceBackend.sendMessage(
                        bobContact, "status update must remain persisted")
                .toCompletableFuture().get(3, TimeUnit.SECONDS);
        assertEquals(MessageDeliveryStatus.PERSISTED,
                acknowledgement.deliveryStatus());

        bobBackend.close();
        aliceBackend.close();
    }

    @Test
    void historyIsEmptyForNewConversationAndRejectsUnknownContact() throws Exception {
        SocketChatBackend aliceBackend = login(alice);
        ContactItem bobContact = onlyContact(aliceBackend, bob.getId(), "Bob", false);

        assertTrue(aliceBackend.getHistory(bobContact)
                .toCompletableFuture().get(3, TimeUnit.SECONDS).isEmpty());

        ContactItem unknownContact = ContactItem.serverUser(999_999, "Unknown", false);
        java.util.concurrent.ExecutionException error = assertThrows(
                java.util.concurrent.ExecutionException.class,
                () -> aliceBackend.getHistory(unknownContact)
                        .toCompletableFuture().get(3, TimeUnit.SECONDS));
        assertTrue(error.getCause().getMessage().contains("INVALID_CONTACT"));
    }

    @Test
    void historyCannotExposeAnotherUsersConversation() throws Exception {
        Utilisateur charlie = new Utilisateur(
                0, "Charlie", "charlie@example.test", "charlie-test-secret",
                StatutUtilisateur.DECONNECTE);
        new UtilisateurDAOImpl().ajouter(charlie);
        new MessageDAOImpl().enregistrerMessagePrive(
                alice.getId(), bob.getId(), "private-alice-bob", "Alice and Bob only");

        SocketChatBackend charlieBackend = login(charlie);
        List<ContactItem> contacts = charlieBackend.getContacts();
        assertEquals(2, contacts.size());
        assertTrue(contacts.stream().noneMatch(contact -> contact.userId() == charlie.getId()));

        ContactItem forgedAlice = ContactItem.serverUser(alice.getId(), "Alice", false);
        assertTrue(charlieBackend.getHistory(forgedAlice)
                .toCompletableFuture().get(3, TimeUnit.SECONDS).isEmpty());
    }

    @Test
    void malformedStructuredHistoryRequestReturnsJsonError() throws Exception {
        try (Socket console = new Socket("localhost", port);
             var input = new java.io.BufferedReader(
                     new java.io.InputStreamReader(console.getInputStream()));
             var output = new java.io.PrintWriter(console.getOutputStream(), true)) {
            output.println(AuthenticationProtocol.encodeRequest(
                    alice.getEmail(), "alice-test-secret"));
            AuthenticationProtocol.Response auth =
                    AuthenticationProtocol.decodeResponse(input.readLine());
            assertTrue(auth instanceof AuthenticationProtocol.Response.Success);
            output.println(ChatProtocol.HELLO);
            assertEquals(ChatProtocol.READY, input.readLine());

            output.println("{\"type\":\"HISTORY_REQUEST\","
                    + "\"requestId\":\"malformed-1\",\"contactId\":0,\"limit\":500}");
            DataProtocol.Response response = DataProtocol.decodeResponse(input.readLine());
            assertTrue(response instanceof DataProtocol.ErrorResponse);
            assertEquals("MALFORMED_REQUEST",
                    ((DataProtocol.ErrorResponse) response).code());
        }
    }

    @Test
    void legacyHistoryMarksAllUnreadMessagesBeyond500AsRead() throws Exception {
        MessageDAOImpl dao = new MessageDAOImpl();
        for (int i = 0; i < 505; i++) {
            dao.enregistrerMessagePrive(
                    alice.getId(),
                    bob.getId(),
                    "legacy-bulk-" + i,
                    "legacy-" + i);
        }

        try (Socket console = new Socket("localhost", port);
             var input = new java.io.BufferedReader(
                     new java.io.InputStreamReader(console.getInputStream()));
             var output = new java.io.PrintWriter(console.getOutputStream(), true)) {
            output.println(bob.getEmail());
            output.println("bob-test-secret");
            assertTrue(input.readLine().startsWith("Bienvenue Bob"));
            output.println("/history " + alice.getId());

            int messageLines = 0;
            String line;
            while ((line = input.readLine()) != null) {
                if ("===== FIN HISTORIQUE =====".equals(line)) {
                    break;
                }
                if (line.startsWith("[") && line.contains(" : ")) {
                    messageLines++;
                }
            }
            assertEquals(500, messageLines);
        }

        assertEquals(0, count(
                "SELECT COUNT(*) FROM message m "
                        + "WHERE m.expediteur_id = " + alice.getId()
                        + " AND m.lu = 0"));
    }

    @Test
    void legacyConsoleMessageIsFramedForUiAndRemainsPersisted() throws Exception {
        SocketChatBackend bobBackend = login(bob);
        BlockingQueue<ChatMessage> incoming = new LinkedBlockingQueue<>();
        bobBackend.setOnMessageReceived(incoming::add);

        try (Socket console = new Socket("localhost", port);
             var input = new java.io.BufferedReader(
                     new java.io.InputStreamReader(console.getInputStream()));
             var output = new java.io.PrintWriter(console.getOutputStream(), true)) {
            output.println(alice.getEmail());
            output.println("alice-test-secret");
            assertTrue(input.readLine().startsWith("Bienvenue Alice"));
            output.println("/msg " + bob.getId() + " legacy hello");
            ChatMessage event = incoming.poll(3, TimeUnit.SECONDS);
            assertNotNull(event);
            assertEquals("legacy hello", event.text());
            assertTrue(input.readLine().contains("Message envoyé"));
        }

        List<ChatMessage> history = bobBackend.getHistory(
                onlyContact(bobBackend, alice.getId(), "Alice", false))
                .toCompletableFuture().get(3, TimeUnit.SECONDS);
        assertEquals("legacy hello", history.getFirst().text());
    }

    @Test
    void disconnectingClientsOnlyRemovesTheirOwnRegistryEntries() throws Exception {
        SocketChatBackend aliceBackend = login(alice);
        SocketChatBackend bobBackend = login(bob);
        ClientHandler activeBob = clientManager.getClient(bob.getId());

        try (Socket staleSocket = new Socket()) {
            assertFalse(clientManager.removeClient(
                    bob.getId(), new ClientHandler(staleSocket, clientManager)));
        }
        assertSame(activeBob, clientManager.getClient(bob.getId()));

        aliceBackend.close();
        aliceBackend.close();
        assertTrue(waitForDisconnect(alice.getId()));
        assertNull(clientManager.getClient(alice.getId()));
        assertSame(activeBob, clientManager.getClient(bob.getId()));

        bobBackend.close();
        assertTrue(waitForDisconnect(bob.getId()));
        assertEquals(0, clientManager.getConnectedClientsCount());
    }

    @Test
    void unexpectedSocketClosureCleansUpOnlyThatClient() throws Exception {
        SocketChatBackend bobBackend = login(bob);
        try (Socket rawAlice = new Socket("localhost", port);
             var input = new java.io.BufferedReader(
                     new java.io.InputStreamReader(rawAlice.getInputStream()));
             var output = new java.io.PrintWriter(rawAlice.getOutputStream(), true)) {
            output.println(AuthenticationProtocol.encodeRequest(
                    alice.getEmail(), "alice-test-secret"));
            assertTrue(AuthenticationProtocol.decodeResponse(input.readLine())
                    instanceof AuthenticationProtocol.Response.Success);
            output.println(ChatProtocol.HELLO);
            assertEquals(ChatProtocol.READY, input.readLine());
            output.println(ChatProtocol.JSON_HELLO);
            assertEquals(ChatProtocol.JSON_READY, input.readLine());
            assertTrue(clientManager.isConnected(alice.getId()));

            rawAlice.setSoLinger(true, 0);
            rawAlice.close();
        }

        assertTrue(waitForDisconnect(alice.getId()));
        assertNull(clientManager.getClient(alice.getId()));
        assertTrue(clientManager.isConnected(bob.getId()));
        assertEquals(1, clientManager.getConnectedClientsCount());
        bobBackend.close();
        assertTrue(waitForDisconnect(bob.getId()));
    }

    @Test
    void replacementRegistrationWaitsForPriorStatusUpdate() throws Exception {
        UtilisateurDAOImpl users = new UtilisateurDAOImpl();
        CountDownLatch allowOldStatusUpdate = new CountDownLatch(1);
        try (Socket oldSocket = new Socket();
             Socket replacementSocket = new Socket()) {
            ClientHandler oldHandler = new ClientHandler(oldSocket, clientManager);
            ClientHandler replacementHandler =
                    new ClientHandler(replacementSocket, clientManager);
            assertTrue(clientManager.addClient(alice.getId(), oldHandler, () ->
                    updateUserStatus(users, alice.getId(), StatutUtilisateur.CONNECTE)));

            CountDownLatch oldStatusUpdateStarted = new CountDownLatch(1);
            CountDownLatch replacementAttemptStarted = new CountDownLatch(1);
            CountDownLatch replacementStatusUpdated = new CountDownLatch(1);

            Future<Boolean> oldDisconnect = handlers.submit(() ->
                    clientManager.removeClient(alice.getId(), oldHandler, () -> {
                        oldStatusUpdateStarted.countDown();
                        awaitLatch(allowOldStatusUpdate);
                        updateUserStatus(users, alice.getId(), StatutUtilisateur.DECONNECTE);
                    }));
            assertTrue(oldStatusUpdateStarted.await(2, TimeUnit.SECONDS));

            Future<Boolean> replacement = handlers.submit(() -> {
                replacementAttemptStarted.countDown();
                return clientManager.addClient(alice.getId(), replacementHandler, () -> {
                    updateUserStatus(users, alice.getId(), StatutUtilisateur.CONNECTE);
                    replacementStatusUpdated.countDown();
                });
            });
            assertTrue(replacementAttemptStarted.await(2, TimeUnit.SECONDS));
            assertFalse(replacementStatusUpdated.await(100, TimeUnit.MILLISECONDS),
                    "Replacement status must wait for the prior disconnect status update.");

            allowOldStatusUpdate.countDown();
            assertTrue(oldDisconnect.get(2, TimeUnit.SECONDS));
            assertTrue(replacement.get(2, TimeUnit.SECONDS));
            assertTrue(replacementStatusUpdated.await(2, TimeUnit.SECONDS));
            assertSame(replacementHandler, clientManager.getClient(alice.getId()));
            assertEquals(
                    StatutUtilisateur.CONNECTE,
                    users.rechercher(alice.getId()).getStatut());

            assertTrue(clientManager.removeClient(alice.getId(), replacementHandler, () ->
                    updateUserStatus(users, alice.getId(), StatutUtilisateur.DECONNECTE)));
        } finally {
            allowOldStatusUpdate.countDown();
        }
    }

    private static void updateUserStatus(
            UtilisateurDAOImpl users,
            int userId,
            StatutUtilisateur status) {
        try {
            users.modifierStatut(userId, status);
        } catch (java.sql.SQLException e) {
            throw new IllegalStateException("Could not update test account status.", e);
        }
    }

    private static void awaitLatch(CountDownLatch latch) {
        try {
            if (!latch.await(3, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Test did not release a status transition.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static final class PausingRemovalClientManager extends ClientManager {
        private final int pausedUserId;
        private final AtomicBoolean pauseNextRemoval = new AtomicBoolean(true);
        private final CountDownLatch removalPaused = new CountDownLatch(1);
        private final CountDownLatch allowRemovalReturn = new CountDownLatch(1);

        private PausingRemovalClientManager(int pausedUserId) {
            this.pausedUserId = pausedUserId;
        }

        @Override
        public boolean removeClient(
                int userId,
                ClientHandler handler,
                Runnable afterRemoved) {
            boolean removed = super.removeClient(userId, handler, afterRemoved);
            if (removed && userId == pausedUserId
                    && pauseNextRemoval.compareAndSet(true, false)) {
                removalPaused.countDown();
                awaitLatch(allowRemovalReturn);
            }
            return removed;
        }
    }

    private SocketChatBackend login(Utilisateur user) throws Exception {
        SocketChatBackend backend = new SocketChatBackend("localhost", port);
        backends.add(backend);
        assertTrue(backend.login(user.getEmail(), user.getMotdepasse()));
        return backend;
    }

    private static ContactItem onlyContact(
            SocketChatBackend backend,
            int expectedId,
            String expectedName,
            boolean expectedOnline) throws Exception {
        List<ContactItem> contacts = backend.getContacts();
        assertEquals(1, contacts.size());
        ContactItem contact = contacts.getFirst();
        assertEquals(expectedId, contact.userId());
        assertEquals(expectedName, contact.name());
        assertEquals(expectedOnline, contact.online());
        return contact;
    }

    private boolean waitForDisconnect(int userId) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (clientManager.isConnected(userId) && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        return !clientManager.isConnected(userId);
    }

    private int count(String sql) throws Exception {
        try (Connection connection = DatabaseConnection.seConnecter();
             Statement statement = connection.createStatement();
             var result = statement.executeQuery(sql)) {
            result.next();
            return result.getInt(1);
        }
    }
}
