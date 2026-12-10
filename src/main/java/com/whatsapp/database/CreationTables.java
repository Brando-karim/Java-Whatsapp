package com.whatsapp.database;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

public class CreationTables {

    // A appeler une seule fois au demarrage de l'application
    public static void creerTables() {

        Connection c = com.whatsapp.database.DatabaseConnection.seConnecter();

        if (c == null) {
            System.out.println("Impossible de creer les tables : pas de connexion");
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
                    + "type TEXT NOT NULL, "          // 'PRIVEE' ou 'GROUPE'
                    + "dateCreation TEXT NOT NULL, "
                    + "nom TEXT, "                    // seulement pour les groupes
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
                    + "type TEXT NOT NULL, "          // 'NORMAL' ou 'VOCAL'
                    + "contenu TEXT, "
                    + "cheminAudio TEXT, "
                    + "duree INTEGER, "
                    + "dateEnvoi TEXT NOT NULL)");

            st.execute("CREATE TABLE IF NOT EXISTS fichier ("
                    + "id INTEGER PRIMARY KEY AUTOINCREMENT, "
                    + "message_id INTEGER NOT NULL, "
                    + "nom TEXT NOT NULL, "
                    + "chemin TEXT NOT NULL, "
                    + "format TEXT, "
                    + "taille REAL)");

            System.out.println("Tables creees !");

        } catch (SQLException e) {
            e.printStackTrace();
        } finally {
            com.whatsapp.database.DatabaseConnection.seDeconnecter();
        }
    }
}
