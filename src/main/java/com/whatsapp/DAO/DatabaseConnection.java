
package com.whatsapp.DAO;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

public class DatabaseConnection {

    private static final String DEFAULT_DATABASE_PATH = "whatsapp.db";

    public static Connection seConnecter() {

        try {
            Class.forName("org.sqlite.JDBC");

            String databasePath = System.getProperty(
                    "whatsapp.database.path",
                    DEFAULT_DATABASE_PATH);
            if (databasePath.isBlank()) {
                databasePath = DEFAULT_DATABASE_PATH;
            }
            Connection connexion = DriverManager.getConnection("jdbc:sqlite:" + databasePath);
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
