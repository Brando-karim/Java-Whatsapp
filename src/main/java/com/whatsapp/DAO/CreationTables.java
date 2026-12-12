
package com.whatsapp.DAO;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;

public class CreationTables {

        // À appeler au démarrage de l'application
        public static void creerTables() {

                try (Connection c = DatabaseConnection.seConnecter()) {

                        if (c == null) {
                                System.out.println(
                                                "Impossible de créer les tables : pas de connexion");
                                return;
                        }

                        try (Statement st = c.createStatement()) {

                                st.execute("CREATE TABLE IF NOT EXISTS utilisateur ("
                                                + "id INTEGER PRIMARY KEY AUTOINCREMENT, "
                                                + "nom TEXT NOT NULL, "
                                                + "email TEXT NOT NULL UNIQUE, "
                                                + "motdepasse TEXT NOT NULL, "
                                                + "statut TEXT NOT NULL)");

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
                                                + "lu INTEGER NOT NULL DEFAULT 0)");

                                boolean colonneLuExiste = false;

                                try (ResultSet rs = st.executeQuery("PRAGMA table_info(message)")) {
                                        while (rs.next()) {
                                                if ("lu".equalsIgnoreCase(rs.getString("name"))) {
                                                        colonneLuExiste = true;
                                                        break;
                                                }
                                        }
                                }

                                if (!colonneLuExiste) {
                                        st.execute("ALTER TABLE message ADD COLUMN lu INTEGER NOT NULL DEFAULT 0");
                                }
                                st.execute("CREATE TABLE IF NOT EXISTS fichier ("
                                                + "id INTEGER PRIMARY KEY AUTOINCREMENT, "
                                                + "message_id INTEGER NOT NULL, "
                                                + "nom TEXT NOT NULL, "
                                                + "chemin TEXT NOT NULL, "
                                                + "format TEXT, "
                                                + "taille REAL)");

                                System.out.println("Tables créées !");
                        }

                } catch (Exception e) {
                        System.out.println("Erreur lors de la création des tables : "
                                        + e.getMessage());
                }
        }
}
