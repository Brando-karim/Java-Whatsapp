package com.whatsapp.DAO;

import com.whatsapp.model.ConversationPrivee;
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
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ResourceLock(Resources.SYSTEM_PROPERTIES)
class ConversationDAOImplTest {

    @TempDir
    Path tempDir;

    private String previousDatabasePath;
    private Utilisateur alice;
    private Utilisateur bob;

    @BeforeEach
    void setUp() throws Exception {
        previousDatabasePath = System.getProperty("whatsapp.database.path");
        System.setProperty(
                "whatsapp.database.path",
                tempDir.resolve("conversations.db").toString());
        CreationTables.creerTablesOuLever();

        UtilisateurDAOImpl users = new UtilisateurDAOImpl();
        alice = new Utilisateur(
                0,
                "Alice",
                "alice@example.test",
                "alice-secret",
                StatutUtilisateur.DECONNECTE);
        bob = new Utilisateur(
                0,
                "Bob",
                "bob@example.test",
                "bob-secret",
                StatutUtilisateur.DECONNECTE);
        users.ajouter(alice);
        users.ajouter(bob);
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
    void privateConversationIsMappedAndReusedByMessagePersistence() throws Exception {
        ConversationPrivee conversation = new ConversationPrivee(
                0,
                LocalDateTime.now(),
                alice,
                bob);
        ConversationDAOImpl conversations = new ConversationDAOImpl();
        conversations.ajouter(conversation);

        assertTrue(conversation.getId() > 0);
        assertEquals(
                conversation.getId(),
                new MessageDAOImpl().enregistrerMessagePrive(
                        alice.getId(),
                        bob.getId(),
                        "conversation-request",
                        "hello")
                        .conversationId());
        assertEquals(1, tableCount("private_conversation_pair"));
        assertEquals(1, tableCount("conversation"));
    }

    @Test
    void deletingPrivateConversationRemovesPairMapping() throws Exception {
        ConversationPrivee conversation = new ConversationPrivee(
                0,
                LocalDateTime.now(),
                alice,
                bob);
        ConversationDAOImpl conversations = new ConversationDAOImpl();
        conversations.ajouter(conversation);

        conversations.supprimer(conversation.getId());

        assertEquals(0, tableCount("private_conversation_pair"));
        assertEquals(0, tableCount("conversation"));
    }

    private int tableCount(String table) throws Exception {
        try (Connection con = DriverManager.getConnection(
                "jdbc:sqlite:" + System.getProperty("whatsapp.database.path"));
             Statement statement = con.createStatement();
             ResultSet rs = statement.executeQuery("SELECT COUNT(*) FROM " + table)) {
            assertTrue(rs.next());
            return rs.getInt(1);
        }
    }
}
