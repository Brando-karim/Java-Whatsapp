
package com.whatsapp.DAO;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

public class DatabaseConnection {

    private static final String DEFAULT_DATABASE_PATH = "whatsapp.db";

    public static Connection seConnecter() {
        return connect(false);
    }

    // Reserve the writer before a read-modify-write sequence. Two deferred
    // readers cannot both upgrade their locks, even with busy_timeout set.
    static Connection forWriteTransaction() {
        return connect(true);
    }

    private static Connection connect(boolean immediate) {

        try {
            Class.forName("org.sqlite.JDBC");

            String databasePath = System.getProperty(
                    "whatsapp.database.path",
                    DEFAULT_DATABASE_PATH);
            if (databasePath.isBlank()) {
                databasePath = DEFAULT_DATABASE_PATH;
            }
            var options = new java.util.Properties();
            if (immediate) options.setProperty("transaction_mode", "IMMEDIATE");
            Connection connexion = DriverManager.getConnection("jdbc:sqlite:" + databasePath, options);
            try (var statement = connexion.createStatement()) {
                statement.execute("PRAGMA busy_timeout = 5000");
                statement.execute("PRAGMA foreign_keys = ON");
            }
            return connexion;

        } catch (ClassNotFoundException | SQLException e) {
            System.out.println("Erreur de connexion : " + e.getMessage());
            return null;
        }
    }

    public static void seDeconnecter(Connection connexion) {

        if (connexion != null) {
            try {
                connexion.close();
            } catch (SQLException e) {
                System.out.println("Erreur de fermeture : " + e.getMessage());
            }
        }
    }
}
