
package com.whatsapp.database;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

public class DatabaseInitializer {

    public static void initialize() {

        try (Connection connection = DatabaseConnection.getConnection();
             Statement statement = connection.createStatement()) {

            // 1. Table utilisateur
            statement.execute("""
                CREATE TABLE IF NOT EXISTS utilisateur (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    nom TEXT NOT NULL,
                    email TEXT NOT NULL UNIQUE,
                    mot_de_passe_hash TEXT NOT NULL,
                    statut TEXT NOT NULL DEFAULT 'DECONNECTE'
                        CHECK(statut IN ('CONNECTE', 'DECONNECTE'))
                )
            """);

            // 2. Table conversation
            statement.execute("""
                CREATE TABLE IF NOT EXISTS conversation (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    date_creation TEXT NOT NULL,
                    type TEXT NOT NULL
                        CHECK(type IN ('PRIVEE', 'GROUPE'))
                )
            """);

            // 3. Table des participants
            statement.execute("""
                CREATE TABLE IF NOT EXISTS conversation_participant (
                    conversation_id INTEGER NOT NULL,
                    utilisateur_id INTEGER NOT NULL,

                    PRIMARY KEY (conversation_id, utilisateur_id),

                    FOREIGN KEY (conversation_id)
                        REFERENCES conversation(id)
                        ON DELETE CASCADE,

                    FOREIGN KEY (utilisateur_id)
                        REFERENCES utilisateur(id)
                        ON DELETE CASCADE
                )
            """);

            // 4. Table message
            statement.execute("""
                CREATE TABLE IF NOT EXISTS message (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    conversation_id INTEGER NOT NULL,
                    expediteur_id INTEGER NOT NULL,
                    contenu TEXT NOT NULL,
                    date_envoi TEXT NOT NULL,
                    type TEXT NOT NULL DEFAULT 'NORMAL'
                        CHECK(type IN ('NORMAL', 'VOCAL')),

                    FOREIGN KEY (conversation_id)
                        REFERENCES conversation(id)
                        ON DELETE CASCADE,

                    FOREIGN KEY (expediteur_id)
                        REFERENCES utilisateur(id)
                        ON DELETE CASCADE
                )
            """);

            // 5. Table groupe
            statement.execute("""
                CREATE TABLE IF NOT EXISTS groupe (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    conversation_id INTEGER NOT NULL UNIQUE,
                    nom TEXT NOT NULL,
                    description TEXT,

                    FOREIGN KEY (conversation_id)
                        REFERENCES conversation(id)
                        ON DELETE CASCADE
                )
            """);

            // 6. Table fichier
            statement.execute("""
                CREATE TABLE IF NOT EXISTS fichier (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    message_id INTEGER NOT NULL,
                    nom TEXT NOT NULL,
                    chemin TEXT NOT NULL,
                    format TEXT,
                    taille REAL,

                    FOREIGN KEY (message_id)
                        REFERENCES message(id)
                        ON DELETE CASCADE
                )
            """);

            System.out.println(
                    "Base de données initialisée avec succès !"
            );

        } catch (SQLException e) {

            System.err.println(
                    "Erreur lors de l'initialisation de la base : "
                            + e.getMessage()
            );

            throw new RuntimeException(
                    "Impossible d'initialiser la base de données.", e
            );
        }
    }
}
