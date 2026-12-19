package com.whatsapp.DAO;

import com.whatsapp.model.ContactInfo;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class UtilisateurContactTest {

    @Test
    void contactQueryExcludesCurrentUserAndReturnsOnlySafeFields() throws Exception {
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite::memory:")) {
            try (var statement = connection.createStatement()) {
                statement.execute("""
                        CREATE TABLE utilisateur (
                            id INTEGER PRIMARY KEY,
                            nom TEXT NOT NULL,
                            email TEXT NOT NULL,
                            motdepasse TEXT NOT NULL,
                            statut TEXT NOT NULL
                        )
                        """);
            }
            try (PreparedStatement insert = connection.prepareStatement(
                    "INSERT INTO utilisateur (id, nom, email, motdepasse, statut) "
                            + "VALUES (?, ?, ?, ?, ?)")) {
                addUser(insert, 1, "Alice", "alice@example.com", "alice-password");
                addUser(insert, 2, "Bob", "bob@example.com", "bob-password");
            }

            List<ContactInfo> contacts =
                    new UtilisateurDAOImpl().afficherContactsExcluant(connection, 1);

            assertEquals(1, contacts.size());
            assertEquals(new ContactInfo(2, "Bob", false), contacts.getFirst());
            assertFalse(contacts.toString().contains("password"));
        }
    }

    private static void addUser(
            PreparedStatement insert,
            int id,
            String name,
            String email,
            String password) throws Exception {
        insert.setInt(1, id);
        insert.setString(2, name);
        insert.setString(3, email);
        insert.setString(4, password);
        insert.setString(5, "DECONNECTE");
        insert.executeUpdate();
    }
}
