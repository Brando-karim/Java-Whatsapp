
package com.whatsapp.database;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

public class DatabaseConnection {

    private static String url = "jdbc:sqlite:whatsapp.db";
    private static Connection connexion = null;
    public static Connection seConnecter() {

        try {
            Class.forName("org.sqlite.JDBC");
            connexion = DriverManager.getConnection(url);
            System.out.println("Connexion à SQLite réussie !");
        }
        catch (Exception e) {
            System.out.println("Erreur de connexion : " + e.getMessage());
        }

        return connexion;
    }

    public static void seDeconnecter() {

        if (connexion != null) {
            try {
                connexion.close();
                connexion = null;

                System.out.println("Déconnexion réussie !");

            } catch (SQLException e) {
                e.printStackTrace();
            }
        }
    }
}
