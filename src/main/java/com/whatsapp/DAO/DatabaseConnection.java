
package com.whatsapp.DAO;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

public class DatabaseConnection {

    private static final String URL = "jdbc:sqlite:whatsapp.db";

    public static Connection seConnecter() {

        try {
            Class.forName("org.sqlite.JDBC");

            Connection connexion = DriverManager.getConnection(URL);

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
