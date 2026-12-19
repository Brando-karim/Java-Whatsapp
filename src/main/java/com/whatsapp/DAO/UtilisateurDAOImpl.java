
package com.whatsapp.DAO;

import com.whatsapp.model.ContactInfo;
import com.whatsapp.model.StatutUtilisateur;
import com.whatsapp.model.Utilisateur;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

public class UtilisateurDAOImpl implements IUtilisateurDAO {

    @Override
    public void ajouter(Utilisateur u) {
        String sql = "INSERT INTO utilisateur (nom, email, motdepasse, statut) VALUES (?, ?, ?, ?)";

        try (Connection con = DatabaseConnection.seConnecter()) {

            if (con == null) {
                System.out.println("Impossible de se connecter à SQLite.");
                return;
            }

            try (PreparedStatement ps = con.prepareStatement(
                    sql, Statement.RETURN_GENERATED_KEYS)) {

                ps.setString(1, u.getNom());
                ps.setString(2, u.getEmail());
                ps.setString(3, u.getMotdepasse());
                ps.setString(4, u.getStatut().name());

                ps.executeUpdate();

                try (ResultSet rs = ps.getGeneratedKeys()) {
                    if (rs.next()) {
                        u.setId(rs.getInt(1));
                    }
                }
            }

        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    @Override
    public Utilisateur rechercher(int id) {
        String sql = "SELECT id, nom, email, motdepasse, statut FROM utilisateur WHERE id = ?";
        Utilisateur u = null;

        try (Connection con = DatabaseConnection.seConnecter()) {

            if (con == null) return null;

            try (PreparedStatement ps = con.prepareStatement(sql)) {
                ps.setInt(1, id);

                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        u = creerUtilisateur(rs);
                    }
                }
            }

        } catch (Exception e) {
            e.printStackTrace();
        }

        return u;
    }

    @Override
    public List<Utilisateur> afficher() {
        String sql = "SELECT id, nom, email, motdepasse, statut FROM utilisateur";
        List<Utilisateur> result = new ArrayList<>();

        try (Connection con = DatabaseConnection.seConnecter()) {

            if (con == null) return result;

            try (PreparedStatement ps = con.prepareStatement(sql);
                 ResultSet rs = ps.executeQuery()) {

                while (rs.next()) {
                    result.add(creerUtilisateur(rs));
                }
            }

        } catch (Exception e) {
            e.printStackTrace();
        }

        return result;
    }

    @Override
    public void modifier(Utilisateur u) {
        String sql = "UPDATE utilisateur SET nom = ?, email = ?, motdepasse = ?, statut = ? WHERE id = ?";

        try (Connection con = DatabaseConnection.seConnecter()) {

            if (con == null) return;

            try (PreparedStatement ps = con.prepareStatement(sql)) {
                ps.setString(1, u.getNom());
                ps.setString(2, u.getEmail());
                ps.setString(3, u.getMotdepasse());
                ps.setString(4, u.getStatut().name());
                ps.setInt(5, u.getId());

                ps.executeUpdate();
            }

        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public void modifierStatut(int utilisateurId, StatutUtilisateur statut)
            throws SQLException {
        try (Connection con = DatabaseConnection.seConnecter()) {
            if (con == null) {
                throw new SQLException("Unable to connect to the user database.");
            }
            try (PreparedStatement ps = con.prepareStatement(
                    "UPDATE utilisateur SET statut = ? WHERE id = ?")) {
                ps.setString(1, statut.name());
                ps.setInt(2, utilisateurId);
                if (ps.executeUpdate() != 1) {
                    throw new SQLException("Could not update status for user " + utilisateurId);
                }
            }
        }
    }

    @Override
    public void supprimer(int id) {
        String sql = "DELETE FROM utilisateur WHERE id = ?";

        try (Connection con = DatabaseConnection.seConnecter()) {

            if (con == null) return;

            try (PreparedStatement ps = con.prepareStatement(sql)) {
                ps.setInt(1, id);
                ps.executeUpdate();
            }

        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    @Override
    public Utilisateur rechercherParEmail(String email) {
        String sql = "SELECT id, nom, email, motdepasse, statut FROM utilisateur WHERE email = ?";
        Utilisateur u = null;

        try (Connection con = DatabaseConnection.seConnecter()) {

            if (con == null) return null;

            try (PreparedStatement ps = con.prepareStatement(sql)) {
                ps.setString(1, email);

                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        u = creerUtilisateur(rs);
                    }
                }
            }

        } catch (Exception e) {
            e.printStackTrace();
        }

        return u;
    }

    @Override
    public List<ContactInfo> afficherContactsExcluant(int utilisateurId) throws SQLException {
        try (Connection con = DatabaseConnection.seConnecter()) {
            if (con == null) {
                throw new SQLException("Unable to connect to the contacts database.");
            }
            return afficherContactsExcluant(con, utilisateurId);
        }
    }

    List<ContactInfo> afficherContactsExcluant(Connection con, int utilisateurId)
            throws SQLException {
        String sql = "SELECT id, nom FROM utilisateur WHERE id <> ? ORDER BY id";
        List<ContactInfo> contacts = new ArrayList<>();

        try (PreparedStatement ps = con.prepareStatement(sql)) {
            ps.setInt(1, utilisateurId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    contacts.add(new ContactInfo(
                            rs.getInt("id"),
                            rs.getString("nom"),
                            false));
                }
            }
        }
        return contacts;
    }

    @Override
    public ContactInfo rechercherContactExcluant(int utilisateurId, int contactId)
            throws SQLException {
        if (utilisateurId <= 0 || contactId <= 0 || utilisateurId == contactId) {
            return null;
        }
        String sql = "SELECT id, nom FROM utilisateur WHERE id = ? AND id <> ?";
        try (Connection con = DatabaseConnection.seConnecter()) {
            if (con == null) {
                throw new SQLException("Unable to connect to the contacts database.");
            }
            try (PreparedStatement ps = con.prepareStatement(sql)) {
                ps.setInt(1, contactId);
                ps.setInt(2, utilisateurId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return null;
                    }
                    return new ContactInfo(rs.getInt("id"), rs.getString("nom"), false);
                }
            }
        }
    }

    // Transforme une ligne de la table en objet Utilisateur.
    private Utilisateur creerUtilisateur(ResultSet rs) throws Exception {
        int id = rs.getInt("id");
        String nom = rs.getString("nom");
        String email = rs.getString("email");
        String motdepasse = rs.getString("motdepasse");
        String statut = rs.getString("statut");

        return new Utilisateur(
                id,
                nom,
                email,
                motdepasse,
                StatutUtilisateur.valueOf(statut)
        );
    }
}
