
package com.whatsapp.database;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.nio.file.Files;
import java.nio.file.Path;

public class DatabaseConnection {

    private static final String DATABASE_FOLDER = "data";
    private static final String DATABASE_NAME = "whatsapp.db";

    private static final String DATABASE_URL =
            "jdbc:sqlite:" + DATABASE_FOLDER + "/" + DATABASE_NAME;

    private DatabaseConnection() {
        // Empêche la création d'objets de cette classe.
    }

    public static Connection getConnection() throws SQLException {

        try {
            // Créer le dossier data s'il n'existe pas
            Files.createDirectories(Path.of(DATABASE_FOLDER));

        } catch (Exception e) {
            throw new SQLException(
                    "Impossible de créer le dossier de la base de données.",
                    e
            );
        }

        // Ouvrir la connexion SQLite
        Connection connection =
                DriverManager.getConnection(DATABASE_URL);

        // Activer les clés étrangères
        try (var statement = connection.createStatement()) {
            statement.execute("PRAGMA foreign_keys = ON");
            statement.execute("PRAGMA busy_timeout = 5000");
        }

        return connection;
    }
}
