package com.whatsapp.DAO;

import com.whatsapp.model.ChatMessageInfo;
import com.whatsapp.model.MessageDeliveryStatus;
import com.whatsapp.model.StatutUtilisateur;
import com.whatsapp.model.Utilisateur;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ResourceLock(Resources.SYSTEM_PROPERTIES)
class MessageDAOImplTest {

    @TempDir
    Path tempDir;

    private String previousDatabasePath;
    private Utilisateur alice;
    private Utilisateur bob;
    private MessageDAOImpl dao;

    @BeforeEach
    void setUp() throws Exception {
        previousDatabasePath = System.getProperty("whatsapp.database.path");
        System.setProperty(
                "whatsapp.database.path",
                tempDir.resolve("messages.db").toString());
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
        dao = new MessageDAOImpl();
    }

    @AfterEach
    void restoreDatabaseProperty() {
        if (previousDatabasePath == null) {
            System.clearProperty("whatsapp.database.path");
        } else {
            System.setProperty("whatsapp.database.path", previousDatabasePath);
        }
    }

    @Test
    void duplicateRequestPersistsOneMessageAndOnePrivateConversation() throws Exception {
        ChatMessageInfo first = dao.enregistrerMessagePrive(
                alice.getId(), bob.getId(), "request-1", "hello");
        ChatMessageInfo duplicate = dao.enregistrerMessagePrive(
                alice.getId(), bob.getId(), "request-1", "hello");

        assertEquals(first.id(), duplicate.id());
        assertTrue(duplicate.duplicate());
        assertEquals(MessageDeliveryStatus.PERSISTED, first.deliveryStatus());
        assertEquals(1, tableCount("message"));
        assertEquals(1, tableCount("conversation"));
        assertEquals(1, tableCount("private_conversation_pair"));
        assertThrows(SQLException.class, () -> dao.enregistrerMessagePrive(
                alice.getId(), bob.getId(), "request-1", "different content"));
    }

    @Test
    void simultaneousDuplicateRequestsCreateOneMessageAndConversation() throws Exception {
        ExecutorService workers = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            var first = workers.submit(() -> {
                ready.countDown();
                start.await();
                return dao.enregistrerMessagePrive(
                        alice.getId(), bob.getId(), "same-request", "same text");
            });
            var second = workers.submit(() -> {
                ready.countDown();
                start.await();
                return dao.enregistrerMessagePrive(
                        alice.getId(), bob.getId(), "same-request", "same text");
            });
            assertTrue(ready.await(2, TimeUnit.SECONDS));
            start.countDown();

            ChatMessageInfo firstResult = first.get(10, TimeUnit.SECONDS);
            ChatMessageInfo secondResult = second.get(10, TimeUnit.SECONDS);
            assertEquals(firstResult.id(), secondResult.id());
            assertEquals(1, tableCount("message"));
            assertEquals(1, tableCount("conversation"));
        } finally {
            workers.shutdownNow();
        }
    }

    @Test
    void concurrentSendersAndRetriesShareOneConversation() throws Exception {
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(8)) {
            var results = new java.util.ArrayList<java.util.concurrent.Future<ChatMessageInfo>>();
            for (int i = 0; i < 8; i++) {
                int operation = i % 4;
                results.add(pool.submit(() -> {
                    start.await();
                    boolean forward = operation % 2 == 0;
                    return new MessageDAOImpl().enregistrerMessagePrive(
                            forward ? alice.getId() : bob.getId(),
                            forward ? bob.getId() : alice.getId(),
                            "concurrent-" + operation, "message " + operation);
                }));
            }
            start.countDown();
            for (var result : results) result.get(10, TimeUnit.SECONDS);
        }
        assertEquals(1, tableCount("conversation"));
        assertEquals(1, tableCount("private_conversation_pair"));
        assertEquals(4, tableCount("message"));
    }

    @Test
    void simultaneousFirstMessagesReuseOnePrivateConversation() throws Exception {
        ExecutorService workers = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            var first = workers.submit(() -> {
                ready.countDown();
                start.await();
                return dao.enregistrerMessagePrive(
                        alice.getId(), bob.getId(), "request-a", "from Alice");
            });
            var second = workers.submit(() -> {
                ready.countDown();
                start.await();
                return dao.enregistrerMessagePrive(
                        bob.getId(), alice.getId(), "request-b", "from Bob");
            });
            assertTrue(ready.await(2, TimeUnit.SECONDS));
            start.countDown();

            ChatMessageInfo firstResult = first.get(10, TimeUnit.SECONDS);
            ChatMessageInfo secondResult = second.get(10, TimeUnit.SECONDS);
            assertEquals(firstResult.conversationId(), secondResult.conversationId());
            assertEquals(2, tableCount("message"));
            assertEquals(1, tableCount("conversation"));
        } finally {
            workers.shutdownNow();
        }
    }

    @Test
    void historyIsChronologicalAndMarksOnlyReceivedMessagesRead() throws Exception {
        ChatMessageInfo aliceToBob = dao.enregistrerMessagePrive(
                alice.getId(), bob.getId(), "request-1", "first");
        ChatMessageInfo bobToAlice = dao.enregistrerMessagePrive(
                bob.getId(), alice.getId(), "request-2", "second");

        List<ChatMessageInfo> bobHistory =
                dao.historiquePrivee(bob.getId(), alice.getId(), 20);
        assertEquals(List.of(aliceToBob.id(), bobToAlice.id()),
                bobHistory.stream().map(ChatMessageInfo::id).toList());
        assertTrue(bobHistory.getFirst().read());
        assertFalse(bobHistory.getLast().read());

        List<ChatMessageInfo> aliceHistory =
                dao.historiquePrivee(alice.getId(), bob.getId(), 20);
        assertTrue(aliceHistory.getLast().read());
    }

    @Test
    void deliveryAndReadUpdatesRequireTheMessageRecipient() throws Exception {
        ChatMessageInfo message = dao.enregistrerMessagePrive(
                alice.getId(), bob.getId(), "request-1", "hello");

        assertFalse(dao.marquerCommeLivre(message.id(), alice.getId()));
        assertTrue(dao.marquerCommeLivre(message.id(), bob.getId()));
        assertTrue(dao.marquerCommeLu(message.id(), bob.getId()));
        assertTrue(dao.marquerCommeLu(message.id(), bob.getId()));
        assertEquals(
                MessageDeliveryStatus.DELIVERED,
                dao.historiquePrivee(alice.getId(), bob.getId(), 10).getFirst()
                        .deliveryStatus());
    }

    @Test
    void senderProjectionDoesNotLoadCredentials() throws Exception {
        ChatMessageInfo message =
                dao.enregistrerMessagePrive(alice.getId(), bob.getId(), "request-1", "hello");
        var storedMessage = dao.rechercher(message.id());

        assertEquals("", storedMessage.getExpediteur().getEmail());
        assertEquals("", storedMessage.getExpediteur().getMotdepasse());
        assertFalse(dao.historiquePrivee(bob.getId(), alice.getId(), 10)
                .toString().contains("test-secret"));
    }

    @Test
    void migrationPreservesMessagesInThePreviousSchema() throws Exception {
        String activeDatabasePath = System.getProperty("whatsapp.database.path");
        String legacyDatabasePath = tempDir.resolve("legacy.db").toString();
        try {
            System.setProperty("whatsapp.database.path", legacyDatabasePath);
            try (Connection connection = DriverManager.getConnection(
                    "jdbc:sqlite:" + legacyDatabasePath);
                 Statement statement = connection.createStatement()) {
                statement.execute("CREATE TABLE utilisateur ("
                        + "id INTEGER PRIMARY KEY, nom TEXT NOT NULL, email TEXT NOT NULL, "
                        + "motdepasse TEXT NOT NULL, statut TEXT NOT NULL)");
                statement.execute("CREATE TABLE conversation ("
                        + "id INTEGER PRIMARY KEY, type TEXT NOT NULL, dateCreation TEXT NOT NULL, "
                        + "nom TEXT, description TEXT)");
                statement.execute("CREATE TABLE participant ("
                        + "conversation_id INTEGER NOT NULL, utilisateur_id INTEGER NOT NULL, "
                        + "dateAdhesion TEXT NOT NULL, role TEXT NOT NULL, "
                        + "PRIMARY KEY (conversation_id, utilisateur_id))");
                statement.execute("CREATE TABLE message ("
                        + "id INTEGER PRIMARY KEY, conversation_id INTEGER NOT NULL, "
                        + "expediteur_id INTEGER NOT NULL, type TEXT NOT NULL, contenu TEXT, "
                        + "cheminAudio TEXT, duree INTEGER, dateEnvoi TEXT NOT NULL, "
                        + "lu INTEGER NOT NULL DEFAULT 0)");
                statement.execute("INSERT INTO utilisateur VALUES "
                        + "(1, 'Alice', 'alice@example.test', 'secret-a', 'DECONNECTE'), "
                        + "(2, 'Bob', 'bob@example.test', 'secret-b', 'DECONNECTE')");
                statement.execute("INSERT INTO conversation "
                        + "(id, type, dateCreation) VALUES (9, 'PRIVEE', "
                        + "'2026-12-18T12:00:00')");
                statement.execute("INSERT INTO participant "
                        + "(conversation_id, utilisateur_id, dateAdhesion, role) VALUES "
                        + "(9, 1, '2026-12-18T12:00:00', 'membre'), "
                        + "(9, 2, '2026-12-18T12:00:00', 'membre')");
                statement.execute("INSERT INTO message "
                        + "(id, conversation_id, expediteur_id, type, contenu, dateEnvoi) "
                        + "VALUES (25, 9, 1, 'NORMAL', 'existing message', "
                        + "'2026-12-18T12:01:00')");
            }

            CreationTables.creerTablesOuLever();

            try (Connection connection = DriverManager.getConnection(
                    "jdbc:sqlite:" + legacyDatabasePath);
                 Statement statement = connection.createStatement();
                 var message = statement.executeQuery(
                         "SELECT id, contenu, client_request_id, delivery_status FROM message")) {
                assertTrue(message.next());
                assertEquals(25, message.getInt("id"));
                assertEquals("existing message", message.getString("contenu"));
                assertEquals(null, message.getString("client_request_id"));
                assertEquals("UNKNOWN", message.getString("delivery_status"));
            }
            assertEquals(1, tableCount("private_conversation_pair"));
        } finally {
            System.setProperty("whatsapp.database.path", activeDatabasePath);
        }
    }

    @Test
    void migrationMergesDuplicateLegacyPrivateConversationsAndIsIdempotent() throws Exception {
        String activeDatabasePath = System.getProperty("whatsapp.database.path");
        String legacyDatabasePath = tempDir.resolve("duplicate-legacy.db").toString();
        try {
            System.setProperty("whatsapp.database.path", legacyDatabasePath);
            try (Connection connection = DriverManager.getConnection(
                    "jdbc:sqlite:" + legacyDatabasePath);
                 Statement statement = connection.createStatement()) {
                statement.execute("CREATE TABLE utilisateur ("
                        + "id INTEGER PRIMARY KEY, nom TEXT NOT NULL, email TEXT NOT NULL, "
                        + "motdepasse TEXT NOT NULL, statut TEXT NOT NULL)");
                statement.execute("CREATE TABLE conversation ("
                        + "id INTEGER PRIMARY KEY, type TEXT NOT NULL, dateCreation TEXT NOT NULL, "
                        + "nom TEXT, description TEXT)");
                statement.execute("CREATE TABLE participant ("
                        + "conversation_id INTEGER NOT NULL, utilisateur_id INTEGER NOT NULL, "
                        + "dateAdhesion TEXT NOT NULL, role TEXT NOT NULL, "
                        + "PRIMARY KEY (conversation_id, utilisateur_id))");
                statement.execute("CREATE TABLE message ("
                        + "id INTEGER PRIMARY KEY, conversation_id INTEGER NOT NULL, "
                        + "expediteur_id INTEGER NOT NULL, type TEXT NOT NULL, contenu TEXT, "
                        + "cheminAudio TEXT, duree INTEGER, dateEnvoi TEXT NOT NULL, "
                        + "lu INTEGER NOT NULL DEFAULT 0)");
                statement.execute("INSERT INTO utilisateur VALUES "
                        + "(1, 'Alice', 'alice@example.test', 'secret-a', 'DECONNECTE'), "
                        + "(2, 'Bob', 'bob@example.test', 'secret-b', 'DECONNECTE')");
                statement.execute("INSERT INTO conversation "
                        + "(id, type, dateCreation) VALUES "
                        + "(9, 'PRIVEE', '2026-12-18T12:00:00'), "
                        + "(10, 'PRIVEE', '2026-12-18T13:00:00')");
                statement.execute("INSERT INTO participant "
                        + "(conversation_id, utilisateur_id, dateAdhesion, role) VALUES "
                        + "(9, 1, '2026-12-18T12:00:00', 'membre'), "
                        + "(9, 2, '2026-12-18T12:00:00', 'membre'), "
                        + "(10, 2, '2026-12-18T13:00:00', 'membre'), "
                        + "(10, 1, '2026-12-18T13:00:00', 'membre')");
                statement.execute("INSERT INTO message "
                        + "(id, conversation_id, expediteur_id, type, contenu, dateEnvoi) VALUES "
                        + "(25, 9, 1, 'NORMAL', 'first legacy message', '2026-12-18T12:01:00'), "
                        + "(26, 10, 2, 'NORMAL', 'second legacy message', '2026-12-18T13:01:00')");
            }

            CreationTables.creerTablesOuLever();
            CreationTables.creerTablesOuLever();

            MessageDAOImpl migratedDao = new MessageDAOImpl();
            List<ChatMessageInfo> history =
                    migratedDao.historiquePrivee(1, 2, 500);
            assertEquals(List.of(25, 26),
                    history.stream().map(ChatMessageInfo::id).toList());
            assertEquals(List.of("first legacy message", "second legacy message"),
                    history.stream().map(ChatMessageInfo::content).toList());
            assertEquals(1, tableCount("private_conversation_pair"));
            assertEquals(1, tableCount(
                    "conversation WHERE id = 9"));
            assertEquals(0, tableCount(
                    "conversation WHERE id = 10"));
            assertEquals(2, tableCount("message"));
            assertEquals(2, tableCount("participant"));
        } finally {
            System.setProperty("whatsapp.database.path", activeDatabasePath);
        }
    }

    @Test
    void historyOver500MarksEveryUnreadMessageReadAndIsRepeatable() throws Exception {
        for (int i = 0; i < 505; i++) {
            dao.enregistrerMessagePrive(
                    alice.getId(),
                    bob.getId(),
                    "bulk-" + i,
                    "message-" + i);
        }

        List<ChatMessageInfo> firstPage =
                dao.historiquePrivee(bob.getId(), alice.getId(), 500);
        assertEquals(500, firstPage.size());
        assertEquals(0, unreadCount(bob.getId(), alice.getId()));

        List<ChatMessageInfo> repeated =
                dao.historiquePrivee(bob.getId(), alice.getId(), 500);
        assertEquals(500, repeated.size());
        assertEquals(0, unreadCount(bob.getId(), alice.getId()));
    }

    @Test
    void historyMarksReturnedPersistedMessagesDeliveredAndRepeatedRequestsAreIdempotent()
            throws Exception {
        ChatMessageInfo message = dao.enregistrerMessagePrive(
                alice.getId(), bob.getId(), "offline-1", "offline");
        assertEquals(MessageDeliveryStatus.PERSISTED, message.deliveryStatus());

        List<ChatMessageInfo> history =
                dao.historiquePrivee(bob.getId(), alice.getId(), 500);
        assertEquals(MessageDeliveryStatus.DELIVERED,
                history.getFirst().deliveryStatus());

        List<ChatMessageInfo> repeated =
                dao.historiquePrivee(bob.getId(), alice.getId(), 500);
        assertEquals(MessageDeliveryStatus.DELIVERED,
                repeated.getFirst().deliveryStatus());
    }

    @Test
    void deliveryStatusFailureIsObservableAndUnauthorizedUpdatesFail() throws Exception {
        ChatMessageInfo message = dao.enregistrerMessagePrive(
                alice.getId(), bob.getId(), "delivery-1", "hello");

        assertFalse(dao.marquerCommeLivre(message.id(), alice.getId()));

        try (Connection connection = DatabaseConnection.seConnecter();
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE TRIGGER fail_delivery "
                    + "BEFORE UPDATE OF delivery_status ON message "
                    + "BEGIN SELECT RAISE(ABORT, 'forced delivery failure'); END");
        }

        assertThrows(SQLException.class,
                () -> dao.marquerCommeLivre(message.id(), bob.getId()));
    }

    private int unreadCount(int recipientId, int senderId) throws SQLException {
        try (Connection connection = DatabaseConnection.seConnecter();
             Statement statement = connection.createStatement();
             var rows = statement.executeQuery(
                     "SELECT COUNT(*) FROM message m "
                             + "JOIN private_conversation_pair p "
                             + "ON p.conversation_id = m.conversation_id "
                             + "WHERE m.expediteur_id = " + senderId
                             + " AND m.lu = 0 "
                             + " AND (p.user1_id = " + recipientId
                             + " OR p.user2_id = " + recipientId + ")")) {
            rows.next();
            return rows.getInt(1);
        }
    }

    private int tableCount(String table) throws SQLException {
        try (Connection connection = DatabaseConnection.seConnecter();
             Statement statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT COUNT(*) FROM " + table)) {
            rows.next();
            return rows.getInt(1);
        }
    }
}
