
package com.whatsapp.DAO;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class CreationTables {

        // À appeler au démarrage de l'application
        public static void creerTables() {
                try {
                        creerTablesOuLever();
                        System.out.println("Tables créées !");
                } catch (SQLException e) {
                        System.out.println("Erreur lors de la création des tables : "
                                        + e.getMessage());
                }
        }

        public static void creerTablesOuLever() throws SQLException {
                try (Connection c = DatabaseConnection.seConnecter()) {

                        if (c == null) {
                                throw new SQLException(
                                                "Impossible de créer les tables : pas de connexion");
                        }

                        c.setAutoCommit(false);
                        try (Statement st = c.createStatement()) {

                                st.execute("CREATE TABLE IF NOT EXISTS utilisateur ("
                                                + "id INTEGER PRIMARY KEY AUTOINCREMENT, "
                                                + "nom TEXT NOT NULL, "
                                                + "email TEXT UNIQUE, "
                                                + "motdepasse TEXT NOT NULL, "
                                                + "statut TEXT NOT NULL, "
                                                + "telephone TEXT UNIQUE, "
                                                + "photo_profil TEXT)");
                                migrateUtilisateurTable(c, st);
                                ensureColumn(st, "utilisateur", "password_version",
                                                "INTEGER NOT NULL DEFAULT 0");
                                Passwords.migrate(c);
                                st.execute("""
                                        CREATE TRIGGER IF NOT EXISTS unique_registration_email
                                        BEFORE INSERT ON utilisateur
                                        WHEN EXISTS (SELECT 1 FROM utilisateur
                                                     WHERE email = NEW.email COLLATE NOCASE)
                                        BEGIN SELECT RAISE(ABORT, 'duplicate email'); END
                                        """);

                                st.execute("""
                                        CREATE TRIGGER IF NOT EXISTS unique_registration_phone
                                        BEFORE INSERT ON utilisateur
                                        WHEN NEW.telephone IS NOT NULL AND EXISTS (
                                            SELECT 1 FROM utilisateur
                                            WHERE ltrim(telephone, '+') = ltrim(NEW.telephone, '+'))
                                        BEGIN SELECT RAISE(ABORT, 'duplicate phone'); END
                                        """);

                                st.execute("CREATE TABLE IF NOT EXISTS conversation ("
                                                + "id INTEGER PRIMARY KEY AUTOINCREMENT, "
                                                + "type TEXT NOT NULL, "
                                                + "dateCreation TEXT NOT NULL, "
                                                + "nom TEXT, "
                                                + "description TEXT)");

                                st.execute("CREATE TABLE IF NOT EXISTS participant ("
                                                + "conversation_id INTEGER NOT NULL, "
                                                + "utilisateur_id INTEGER NOT NULL, "
                                                + "dateAdhesion TEXT NOT NULL, "
                                                + "role TEXT NOT NULL, "
                                                + "PRIMARY KEY (conversation_id, utilisateur_id))");
                                st.execute("CREATE TABLE IF NOT EXISTS message ("
                                                + "id INTEGER PRIMARY KEY AUTOINCREMENT, "
                                                + "conversation_id INTEGER NOT NULL, "
                                                + "expediteur_id INTEGER NOT NULL, "
                                                + "type TEXT NOT NULL, "
                                                + "contenu TEXT, "
                                                + "cheminAudio TEXT, "
                                                + "duree INTEGER, "
                                                + "dateEnvoi TEXT NOT NULL, "
                                                + "lu INTEGER NOT NULL DEFAULT 0, "
                                                + "client_request_id TEXT, "
                                                + "delivery_status TEXT NOT NULL DEFAULT 'UNKNOWN')");

                                ensureColumn(st, "message", "lu",
                                                "INTEGER NOT NULL DEFAULT 0");
                                ensureColumn(st, "message", "client_request_id", "TEXT");
                                ensureColumn(
                                                st,
                                                "message",
                                                "delivery_status",
                                                "TEXT NOT NULL DEFAULT 'UNKNOWN'");
                                st.execute("CREATE UNIQUE INDEX IF NOT EXISTS "
                                                + "idx_message_sender_request "
                                                + "ON message (expediteur_id, client_request_id) "
                                                + "WHERE client_request_id IS NOT NULL");

                                st.execute("CREATE TABLE IF NOT EXISTS private_conversation_pair ("
                                                + "user1_id INTEGER NOT NULL, "
                                                + "user2_id INTEGER NOT NULL, "
                                                + "conversation_id INTEGER NOT NULL UNIQUE, "
                                                + "PRIMARY KEY (user1_id, user2_id), "
                                                + "CHECK (user1_id > 0 AND user1_id < user2_id))");

                                mergeLegacyPrivateConversations(c);

                                st.execute("CREATE TABLE IF NOT EXISTS contact ("
                                                + "utilisateur_id INTEGER NOT NULL, "
                                                + "contact_id INTEGER NOT NULL, "
                                                + "date_ajout TEXT NOT NULL, "
                                                + "PRIMARY KEY (utilisateur_id, contact_id), "
                                                + "CHECK (utilisateur_id <> contact_id), "
                                                + "FOREIGN KEY (utilisateur_id) "
                                                + "REFERENCES utilisateur(id) ON DELETE CASCADE, "
                                                + "FOREIGN KEY (contact_id) "
                                                + "REFERENCES utilisateur(id) ON DELETE CASCADE)");
                                st.execute("CREATE INDEX IF NOT EXISTS "
                                                + "idx_contact_contact_id "
                                                + "ON contact (contact_id)");

                                st.execute("CREATE TABLE IF NOT EXISTS fichier ("
                                                + "id INTEGER PRIMARY KEY AUTOINCREMENT, "
                                                + "message_id INTEGER NOT NULL, "
                                                + "sender_id INTEGER, "
                                                + "nom TEXT NOT NULL, "
                                                + "chemin TEXT NOT NULL, "
                                                + "format TEXT, "
                                                + "taille REAL, "
                                                + "mime_type TEXT, "
                                                + "storage_reference TEXT, "
                                                + "type_piece_jointe TEXT NOT NULL DEFAULT 'OTHER', "
                                                + "FOREIGN KEY (message_id) "
                                                + "REFERENCES message(id) ON DELETE CASCADE, "
                                                + "FOREIGN KEY (sender_id) "
                                                + "REFERENCES utilisateur(id) ON DELETE SET NULL)");
                                migrateFichierTable(c, st);
                                ensureColumn(st, "fichier", "payload", "BLOB");
                                st.execute("CREATE INDEX IF NOT EXISTS "
                                                + "idx_fichier_message_id "
                                                + "ON fichier (message_id)");
                                st.execute("CREATE INDEX IF NOT EXISTS "
                                                + "idx_fichier_sender_id "
                                                + "ON fichier (sender_id)");

                                c.commit();
                        } catch (SQLException e) {
                                c.rollback();
                                throw e;
                        } finally {
                                c.setAutoCommit(true);
                        }

                }
        }

        private static void mergeLegacyPrivateConversations(Connection connection)
                        throws SQLException {
                Map<String, Integer> existingMappings = new HashMap<>();
                try (PreparedStatement ps = connection.prepareStatement(
                                "SELECT user1_id, user2_id, conversation_id "
                                                + "FROM private_conversation_pair");
                                ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                                String pair = pairKey(rs.getInt("user1_id"), rs.getInt("user2_id"));
                                existingMappings.put(pair, rs.getInt("conversation_id"));
                        }
                }

                Map<String, List<Integer>> legacyConversations = new HashMap<>();
                try (PreparedStatement ps = connection.prepareStatement(
                                "SELECT c.id AS conversation_id, p.utilisateur_id "
                                                + "FROM conversation c "
                                                + "JOIN participant p ON p.conversation_id = c.id "
                                                + "WHERE c.type = 'PRIVEE' "
                                                + "ORDER BY c.id, p.utilisateur_id");
                                ResultSet rs = ps.executeQuery()) {
                        Map<Integer, List<Integer>> participantsByConversation = new HashMap<>();
                        while (rs.next()) {
                                participantsByConversation
                                                .computeIfAbsent(
                                                                rs.getInt("conversation_id"),
                                                                ignored -> new ArrayList<>())
                                                .add(rs.getInt("utilisateur_id"));
                        }
                        for (Map.Entry<Integer, List<Integer>> entry
                                        : participantsByConversation.entrySet()) {
                                List<Integer> participants = entry.getValue();
                                if (participants.size() != 2
                                                || participants.get(0).equals(participants.get(1))) {
                                        continue;
                                }
                                legacyConversations
                                                .computeIfAbsent(
                                                                pairKey(
                                                                                participants.get(0),
                                                                                participants.get(1)),
                                                                ignored -> new ArrayList<>())
                                                .add(entry.getKey());
                        }
                }

                for (Map.Entry<String, List<Integer>> entry
                                : legacyConversations.entrySet()) {
                        List<Integer> conversationIds = entry.getValue();
                        Collections.sort(conversationIds);

                        Integer canonicalId = existingMappings.get(entry.getKey());
                        if (canonicalId == null
                                        || !conversationExists(connection, canonicalId)) {
                                canonicalId = conversationIds.get(0);
                        }

                        for (int conversationId : conversationIds) {
                                if (conversationId == canonicalId) {
                                        continue;
                                }
                                try (PreparedStatement updateMessages =
                                                connection.prepareStatement(
                                                                "UPDATE message "
                                                                                + "SET conversation_id = ? "
                                                                                + "WHERE conversation_id = ?")) {
                                        updateMessages.setInt(1, canonicalId);
                                        updateMessages.setInt(2, conversationId);
                                        updateMessages.executeUpdate();
                                }
                                try (PreparedStatement deleteParticipants =
                                                connection.prepareStatement(
                                                                "DELETE FROM participant "
                                                                                + "WHERE conversation_id = ?")) {
                                        deleteParticipants.setInt(1, conversationId);
                                        deleteParticipants.executeUpdate();
                                }
                                try (PreparedStatement deleteConversation =
                                                connection.prepareStatement(
                                                                "DELETE FROM conversation "
                                                                                + "WHERE id = ?")) {
                                        deleteConversation.setInt(1, conversationId);
                                        deleteConversation.executeUpdate();
                                }
                        }

                        String[] pairParts = entry.getKey().split(":");
                        int user1 = Integer.parseInt(pairParts[0]);
                        int user2 = Integer.parseInt(pairParts[1]);
                        ensurePrivateParticipants(
                                        connection, canonicalId, user1, user2);
                        try (PreparedStatement upsertPair = connection.prepareStatement(
                                        "INSERT OR REPLACE INTO private_conversation_pair "
                                                        + "(user1_id, user2_id, conversation_id) "
                                                        + "VALUES (?, ?, ?)")) {
                                upsertPair.setInt(1, user1);
                                upsertPair.setInt(2, user2);
                                upsertPair.setInt(3, canonicalId);
                                upsertPair.executeUpdate();
                        }
                }
        }

        private static boolean conversationExists(Connection connection, int conversationId)
                        throws SQLException {
                try (PreparedStatement ps = connection.prepareStatement(
                                "SELECT 1 FROM conversation WHERE id = ?")) {
                        ps.setInt(1, conversationId);
                        try (ResultSet rs = ps.executeQuery()) {
                                return rs.next();
                        }
                }
        }

        private static void ensurePrivateParticipants(
                        Connection connection,
                        int conversationId,
                        int user1,
                        int user2) throws SQLException {
                try (PreparedStatement ps = connection.prepareStatement(
                                "INSERT OR IGNORE INTO participant "
                                                + "(conversation_id, utilisateur_id, dateAdhesion, role) "
                                                + "VALUES (?, ?, ?, 'membre')")) {
                        ps.setInt(1, conversationId);
                        ps.setInt(2, user1);
                        ps.setString(3, java.time.LocalDateTime.now().toString());
                        ps.executeUpdate();
                        ps.setInt(2, user2);
                        ps.executeUpdate();
                }
        }

        private static String pairKey(int user1, int user2) {
                int minimum = Math.min(user1, user2);
                int maximum = Math.max(user1, user2);
                return minimum + ":" + maximum;
        }

        private static void migrateUtilisateurTable(
                        Connection connection,
                        Statement statement) throws SQLException {
                Set<String> columns = tableColumns(statement, "utilisateur");
                boolean emailNullable = isColumnNullable(
                                statement, "utilisateur", "email");
                if (columns.contains("telephone")
                                && columns.contains("photo_profil")
                                && emailNullable) {
                        return;
                }

                statement.execute("DROP TABLE IF EXISTS utilisateur_migration");
                statement.execute("CREATE TABLE utilisateur_migration ("
                                + "id INTEGER PRIMARY KEY AUTOINCREMENT, "
                                + "nom TEXT NOT NULL, "
                                + "email TEXT UNIQUE, "
                                + "motdepasse TEXT NOT NULL, "
                                + "statut TEXT NOT NULL, "
                                + "telephone TEXT UNIQUE, "
                                + "photo_profil TEXT)");
                String telephoneExpression = columns.contains("telephone")
                                ? "telephone"
                                : "NULL";
                String photoExpression = columns.contains("photo_profil")
                                ? "photo_profil"
                                : "NULL";
                statement.execute("INSERT INTO utilisateur_migration "
                                + "(id, nom, email, motdepasse, statut, telephone, photo_profil) "
                                + "SELECT id, nom, email, motdepasse, statut, "
                                + telephoneExpression + ", " + photoExpression
                                + " FROM utilisateur");
                statement.execute("DROP TABLE utilisateur");
                statement.execute("ALTER TABLE utilisateur_migration "
                                + "RENAME TO utilisateur");
                statement.execute("CREATE UNIQUE INDEX IF NOT EXISTS "
                                + "idx_utilisateur_telephone "
                                + "ON utilisateur (telephone) "
                                + "WHERE telephone IS NOT NULL");
        }

        private static void migrateFichierTable(
                        Connection connection,
                        Statement statement) throws SQLException {
                Set<String> columns = tableColumns(statement, "fichier");
                boolean hasRequiredForeignKeys =
                                hasForeignKey(statement, "fichier", "message_id", "message")
                                                && hasForeignKey(
                                                                statement,
                                                                "fichier",
                                                                "sender_id",
                                                                "utilisateur");
                if (columns.contains("sender_id")
                                && columns.contains("mime_type")
                                && columns.contains("storage_reference")
                                && columns.contains("type_piece_jointe")
                                && hasRequiredForeignKeys) {
                        return;
                }

                statement.execute("DROP TABLE IF EXISTS fichier_migration");
                statement.execute("CREATE TABLE fichier_migration ("
                                + "id INTEGER PRIMARY KEY AUTOINCREMENT, "
                                + "message_id INTEGER NOT NULL, "
                                + "sender_id INTEGER, "
                                + "nom TEXT NOT NULL, "
                                + "chemin TEXT NOT NULL, "
                                + "format TEXT, "
                                + "taille REAL, "
                                + "mime_type TEXT, "
                                + "storage_reference TEXT, "
                                + "type_piece_jointe TEXT NOT NULL DEFAULT 'OTHER', "
                                + "FOREIGN KEY (message_id) "
                                + "REFERENCES message(id) ON DELETE CASCADE, "
                                + "FOREIGN KEY (sender_id) "
                                + "REFERENCES utilisateur(id) ON DELETE SET NULL)");

                String senderExpression = columns.contains("sender_id")
                                ? "COALESCE(f.sender_id, m.expediteur_id)"
                                : "m.expediteur_id";
                String mimeExpression = columns.contains("mime_type")
                                ? "f.mime_type"
                                : "f.format";
                String storageExpression = columns.contains("storage_reference")
                                ? "f.storage_reference"
                                : "f.chemin";
                String typeExpression = columns.contains("type_piece_jointe")
                                ? "f.type_piece_jointe"
                                : "'OTHER'";
                statement.execute("INSERT INTO fichier_migration "
                                + "(id, message_id, sender_id, nom, chemin, format, taille, "
                                + "mime_type, storage_reference, type_piece_jointe) "
                                + "SELECT f.id, f.message_id, " + senderExpression
                                + ", f.nom, f.chemin, f.format, f.taille, "
                                + mimeExpression + ", " + storageExpression + ", "
                                + typeExpression
                                + " FROM fichier f "
                                + "LEFT JOIN message m ON m.id = f.message_id");
                statement.execute("DROP TABLE fichier");
                statement.execute("ALTER TABLE fichier_migration RENAME TO fichier");
        }

        private static Set<String> tableColumns(
                        Statement statement,
                        String table) throws SQLException {
                Set<String> columns = new HashSet<>();
                try (ResultSet rs = statement.executeQuery(
                                "PRAGMA table_info(" + table + ")")) {
                        while (rs.next()) {
                                columns.add(rs.getString("name").toLowerCase());
                        }
                }
                return columns;
        }

        private static boolean isColumnNullable(
                        Statement statement,
                        String table,
                        String column) throws SQLException {
                try (ResultSet rs = statement.executeQuery(
                                "PRAGMA table_info(" + table + ")")) {
                        while (rs.next()) {
                                if (column.equalsIgnoreCase(rs.getString("name"))) {
                                        return rs.getInt("notnull") == 0;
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
                                                && targetTable.equalsIgnoreCase(
                                                                rs.getString("table"))) {
                                        return true;
                                }
                        }
                }
                return false;
        }

        private static void ensureColumn(
                        Statement statement,
                        String table,
                        String column,
                        String definition) throws SQLException {
                if (tableColumns(statement, table).contains(column.toLowerCase())) {
                        return;
                }
                statement.execute("ALTER TABLE " + table + " ADD COLUMN "
                                + column + " " + definition);
        }
}
