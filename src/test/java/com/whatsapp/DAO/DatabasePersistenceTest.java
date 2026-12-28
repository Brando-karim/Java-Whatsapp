package com.whatsapp.DAO;

import com.whatsapp.model.ChatMessageInfo;
import com.whatsapp.model.Fichier;
import com.whatsapp.model.GroupInfo;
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
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ResourceLock(Resources.SYSTEM_PROPERTIES)
class DatabasePersistenceTest {

    @TempDir
    Path tempDir;

    private String previousDatabasePath;
    private String databasePath;

    @BeforeEach
    void setUp() {
        previousDatabasePath = System.getProperty("whatsapp.database.path");
        databasePath = tempDir.resolve("persistence.db").toString();
        System.setProperty("whatsapp.database.path", databasePath);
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
    void migrationPreservesLegacyUserAndAttachmentData() throws Exception {
        String legacyPath = tempDir.resolve("legacy.db").toString();
        System.setProperty("whatsapp.database.path", legacyPath);
        try (Connection con = DriverManager.getConnection("jdbc:sqlite:" + legacyPath);
             Statement statement = con.createStatement()) {
            statement.execute("CREATE TABLE utilisateur ("
                    + "id INTEGER PRIMARY KEY, nom TEXT NOT NULL, "
                    + "email TEXT NOT NULL UNIQUE, motdepasse TEXT NOT NULL, "
                    + "statut TEXT NOT NULL)");
            statement.execute("INSERT INTO utilisateur "
                    + "(id, nom, email, motdepasse, statut) VALUES "
                    + "(1, 'Alice', 'alice@example.test', 'secret', 'DECONNECTE')");
            statement.execute("CREATE TABLE conversation ("
                    + "id INTEGER PRIMARY KEY, type TEXT NOT NULL, "
                    + "dateCreation TEXT NOT NULL, nom TEXT, description TEXT)");
            statement.execute("CREATE TABLE participant ("
                    + "conversation_id INTEGER NOT NULL, utilisateur_id INTEGER NOT NULL, "
                    + "dateAdhesion TEXT NOT NULL, role TEXT NOT NULL, "
                    + "PRIMARY KEY (conversation_id, utilisateur_id))");
            statement.execute("CREATE TABLE message ("
                    + "id INTEGER PRIMARY KEY, conversation_id INTEGER NOT NULL, "
                    + "expediteur_id INTEGER NOT NULL, type TEXT NOT NULL, "
                    + "contenu TEXT, cheminAudio TEXT, duree INTEGER, "
                    + "dateEnvoi TEXT NOT NULL, lu INTEGER NOT NULL DEFAULT 0)");
            statement.execute("INSERT INTO message "
                    + "(id, conversation_id, expediteur_id, type, contenu, dateEnvoi) "
                    + "VALUES (10, 1, 1, 'NORMAL', 'hello', '2026-12-23T12:00:00')");
            statement.execute("CREATE TABLE fichier ("
                    + "id INTEGER PRIMARY KEY, message_id INTEGER NOT NULL, "
                    + "nom TEXT NOT NULL, chemin TEXT NOT NULL, format TEXT, taille REAL)");
            statement.execute("INSERT INTO fichier "
                    + "(id, message_id, nom, chemin, format, taille) VALUES "
                    + "(20, 10, 'legacy.png', 'storage/legacy.png', 'image/png', 42)");
        }

        CreationTables.creerTablesOuLever();
        CreationTables.creerTablesOuLever();

        try (Connection con = DriverManager.getConnection("jdbc:sqlite:" + legacyPath);
             Statement statement = con.createStatement()) {
            try (ResultSet rs = statement.executeQuery(
                    "SELECT nom, email, telephone, photo_profil FROM utilisateur "
                            + "WHERE id = 1")) {
                assertTrue(rs.next());
                assertEquals("Alice", rs.getString("nom"));
                assertEquals("alice@example.test", rs.getString("email"));
                assertNull(rs.getString("telephone"));
                assertNull(rs.getString("photo_profil"));
            }
            try (ResultSet rs = statement.executeQuery(
                    "SELECT message_id, sender_id, nom, mime_type, "
                            + "storage_reference, type_piece_jointe FROM fichier "
                            + "WHERE id = 20")) {
                assertTrue(rs.next());
                assertEquals(10, rs.getInt("message_id"));
                assertEquals(1, rs.getInt("sender_id"));
                assertEquals("legacy.png", rs.getString("nom"));
                assertEquals("image/png", rs.getString("mime_type"));
                assertEquals("storage/legacy.png", rs.getString("storage_reference"));
                assertEquals("OTHER", rs.getString("type_piece_jointe"));
            }
            assertTrue(hasForeignKey(statement, "fichier", "message_id", "message"));
            assertTrue(hasForeignKey(statement, "fichier", "sender_id", "utilisateur"));
            assertTrue(hasColumn(statement, "utilisateur", "telephone"));
            assertTrue(hasColumn(statement, "utilisateur", "photo_profil"));
        }
    }

    @Test
    void phoneProfileAndContactPersistenceUseNormalizedValues() throws Exception {
        CreationTables.creerTablesOuLever();
        UtilisateurDAOImpl users = new UtilisateurDAOImpl();
        Utilisateur alice = new Utilisateur(
                0,
                "Alice",
                null,
                "+33 (6) 12-34-56-78",
                "profiles/alice.png",
                "alice-secret",
                StatutUtilisateur.DECONNECTE);
        Utilisateur bob = new Utilisateur(
                0,
                "Bob",
                null,
                "+44 20 7946 0958",
                "profiles/bob.png",
                "bob-secret",
                StatutUtilisateur.DECONNECTE);
        Utilisateur duplicate = new Utilisateur(
                0,
                "Duplicate",
                null,
                "0033 6 12 34 56 78",
                null,
                "duplicate-secret",
                StatutUtilisateur.DECONNECTE);

        users.ajouter(alice);
        users.ajouter(bob);
        assertThrows(SQLException.class, () -> users.ajouter(duplicate));

        assertTrue(alice.getId() > 0);
        assertTrue(bob.getId() > 0);
        assertEquals(0, duplicate.getId());
        Utilisateur found = users.rechercherParTelephone("+33 6 12 34 56 78");
        assertNotNull(found);
        assertEquals(alice.getId(), found.getId());
        assertEquals("+33612345678", found.getTelephone());
        assertEquals("profiles/alice.png", found.getPhotoProfil());

        users.modifierProfil(
                alice.getId(),
                "Alice Renamed",
                "+1 (555) 123-4567",
                "profiles/alice-renamed.png");
        Utilisateur updated = users.rechercher(alice.getId());
        assertEquals("Alice Renamed", updated.getNom());
        assertEquals("+15551234567", updated.getTelephone());
        assertEquals("profiles/alice-renamed.png", updated.getPhotoProfil());

        assertTrue(users.ajouterContact(alice.getId(), bob.getId()));
        assertFalse(users.ajouterContact(alice.getId(), bob.getId()));
        assertTrue(users.estContact(alice.getId(), bob.getId()));
        assertEquals(1, users.afficherContacts(alice.getId()).size());
        users.supprimerContact(alice.getId(), bob.getId());
        assertFalse(users.estContact(alice.getId(), bob.getId()));
    }

    @Test
    void groupMembershipIsPersistedAndListedForEveryMember() throws Exception {
        CreationTables.creerTablesOuLever();
        UtilisateurDAOImpl users = new UtilisateurDAOImpl();
        Utilisateur alice = new Utilisateur(
                0, "Alice", "alice-group@example.test", "secret", StatutUtilisateur.DECONNECTE);
        Utilisateur bob = new Utilisateur(
                0, "Bob", "bob-group@example.test", "secret", StatutUtilisateur.DECONNECTE);
        Utilisateur carol = new Utilisateur(
                0, "Carol", "carol-group@example.test", "secret", StatutUtilisateur.DECONNECTE);
        users.ajouter(alice);
        users.ajouter(bob);
        users.ajouter(carol);
        GroupeDAOImpl groups = new GroupeDAOImpl();

        GroupInfo created = groups.creerGroupe(alice.getId(), "Friends", Set.of(bob.getId()));

        assertEquals("Friends", created.name());
        assertEquals(Set.of(alice.getId(), bob.getId()),
                created.members().stream().map(member -> member.id())
                        .collect(java.util.stream.Collectors.toSet()));
        assertEquals(1, groups.afficherPourUtilisateur(bob.getId()).size());
        assertTrue(groups.afficherPourUtilisateur(carol.getId()).isEmpty());
        assertEquals(created, groups.rechercherInfos(created.id()));
    }

    @Test
    void attachmentMetadataRetainsMessageAndSenderRelationships() throws Exception {
        CreationTables.creerTablesOuLever();
        UtilisateurDAOImpl users = new UtilisateurDAOImpl();
        Utilisateur alice = new Utilisateur(
                0, "Alice", "alice@example.test", "alice-secret",
                StatutUtilisateur.DECONNECTE);
        Utilisateur bob = new Utilisateur(
                0, "Bob", "bob@example.test", "bob-secret",
                StatutUtilisateur.DECONNECTE);
        users.ajouter(alice);
        users.ajouter(bob);
        ChatMessageInfo message = new MessageDAOImpl().enregistrerMessagePrive(
                alice.getId(), bob.getId(), "attachment-request", "hello");

        Fichier attachment = new Fichier(
                0,
                0,
                0,
                "photo.png",
                "storage/photo.png",
                "png",
                123.5,
                "image/png",
                "storage/photo.png",
                "IMAGE");
        FichierDAOImpl dao = new FichierDAOImpl();
        dao.ajouter(attachment, message.id());

        Fichier stored = dao.rechercher(attachment.getId());
        assertNotNull(stored);
        assertEquals(message.id(), stored.getMessageId());
        assertEquals(alice.getId(), stored.getSenderId());
        assertEquals("image/png", stored.getMimeType());
        assertEquals("storage/photo.png", stored.getStorageReference());
        assertEquals("IMAGE", stored.getAttachmentType());

        Fichier legacyAttachment = new Fichier(
                0,
                "legacy.pdf",
                "storage/legacy.pdf",
                "pdf",
                10);
        dao.ajouter(legacyAttachment, message.id());
        Fichier legacyStored = dao.rechercher(legacyAttachment.getId());
        assertEquals("application/pdf", legacyStored.getMimeType());
        assertEquals("storage/legacy.pdf", legacyStored.getStorageReference());
        assertEquals("DOCUMENT", legacyStored.getAttachmentType());
        assertEquals(2, dao.afficherParMessage(message.id()).size());
        assertEquals(2, dao.afficherParExpediteur(alice.getId()).size());
    }

    private static boolean hasColumn(
            Statement statement,
            String table,
            String column) throws SQLException {
        try (ResultSet rs = statement.executeQuery("PRAGMA table_info(" + table + ")")) {
            while (rs.next()) {
                if (column.equalsIgnoreCase(rs.getString("name"))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean hasForeignKey(
            Statement statement,
            String table,
            String fromColumn,
            String targetTable) throws SQLException {
        try (ResultSet rs = statement.executeQuery(
                "PRAGMA foreign_key_list(" + table + ")")) {
            while (rs.next()) {
                if (fromColumn.equalsIgnoreCase(rs.getString("from"))
                        && targetTable.equalsIgnoreCase(rs.getString("table"))) {
                    return true;
                }
            }
        }
        return false;
    }
}
