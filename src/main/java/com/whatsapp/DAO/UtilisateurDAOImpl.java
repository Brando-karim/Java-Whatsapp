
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
    public void ajouter(Utilisateur u) throws SQLException {
        String sql = "INSERT INTO utilisateur "
                + "(nom, email, motdepasse, statut, telephone, photo_profil) "
                + "VALUES (?, ?, ?, ?, ?, ?)";

        try (Connection con = DatabaseConnection.seConnecter()) {

            if (con == null) {
                throw new SQLException("Unable to connect to the user database.");
            }

            try (PreparedStatement ps = con.prepareStatement(
                    sql, Statement.RETURN_GENERATED_KEYS)) {

                ps.setString(1, u.getNom());
                ps.setString(2, blankToNull(u.getEmail()));
                ps.setString(3, u.getMotdepasse());
                ps.setString(4, u.getStatut().name());
                ps.setString(5, normalizePhone(u.getTelephone()));
                ps.setString(6, blankToNull(u.getPhotoProfil()));

                ps.executeUpdate();

                try (ResultSet rs = ps.getGeneratedKeys()) {
                    if (rs.next()) {
                        u.setId(rs.getInt(1));
                    }
                }
            }

        }
    }

    @Override
    public Utilisateur rechercher(int id) {
        String sql = "SELECT id, nom, email, motdepasse, statut, telephone, photo_profil "
                + "FROM utilisateur WHERE id = ?";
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
        String sql = "SELECT id, nom, email, motdepasse, statut, telephone, photo_profil "
                + "FROM utilisateur";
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
        String sql = "UPDATE utilisateur SET nom = ?, email = ?, motdepasse = ?, statut = ?, "
                + "telephone = ?, photo_profil = ? WHERE id = ?";

        try (Connection con = DatabaseConnection.seConnecter()) {

            if (con == null) return;

            try (PreparedStatement ps = con.prepareStatement(sql)) {
                ps.setString(1, u.getNom());
                ps.setString(2, blankToNull(u.getEmail()));
                ps.setString(3, u.getMotdepasse());
                ps.setString(4, u.getStatut().name());
                ps.setString(5, normalizePhone(u.getTelephone()));
                ps.setString(6, blankToNull(u.getPhotoProfil()));
                ps.setInt(7, u.getId());

                ps.executeUpdate();
            }

        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    @Override
    public void modifierProfil(
            int utilisateurId,
            String nom,
            String telephone,
            String photoProfil) throws SQLException {
        if (utilisateurId <= 0) {
            throw new SQLException("Invalid user ID.");
        }
        if (nom == null || nom.isBlank()) {
            throw new SQLException("Display name must not be blank.");
        }
        try (Connection con = DatabaseConnection.seConnecter()) {
            if (con == null) {
                throw new SQLException("Unable to connect to the profile database.");
            }
            try (PreparedStatement ps = con.prepareStatement(
                    "UPDATE utilisateur SET nom = ?, telephone = ?, photo_profil = ? "
                            + "WHERE id = ?")) {
                ps.setString(1, nom.trim());
                ps.setString(2, normalizePhone(telephone));
                ps.setString(3, blankToNull(photoProfil));
                ps.setInt(4, utilisateurId);
                if (ps.executeUpdate() != 1) {
                    throw new SQLException("Could not update profile for user "
                            + utilisateurId);
                }
            }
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
        String sql = "SELECT id, nom, email, motdepasse, statut, telephone, photo_profil "
                + "FROM utilisateur WHERE email = ?";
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
    public Utilisateur rechercherParTelephone(String telephone) {
        String normalized;
        try {
            normalized = normalizePhone(telephone);
        } catch (IllegalArgumentException e) {
            return null;
        }
        if (normalized == null) {
            return null;
        }
        String sql = "SELECT id, nom, email, motdepasse, statut, telephone, photo_profil "
                + "FROM utilisateur WHERE telephone = ?";
        try (Connection con = DatabaseConnection.seConnecter()) {
            if (con == null) return null;
            try (PreparedStatement ps = con.prepareStatement(sql)) {
                ps.setString(1, normalized);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        return creerUtilisateur(rs);
                    }
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        return null;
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

    @Override
    public boolean ajouterContact(int utilisateurId, int contactId) throws SQLException {
        if (utilisateurId <= 0 || contactId <= 0 || utilisateurId == contactId) {
            throw new SQLException("Invalid contact relationship.");
        }
        try (Connection con = DatabaseConnection.seConnecter()) {
            if (con == null) {
                throw new SQLException("Unable to connect to the contacts database.");
            }
            try (PreparedStatement ps = con.prepareStatement(
                    "INSERT OR IGNORE INTO contact "
                            + "(utilisateur_id, contact_id, date_ajout) "
                            + "VALUES (?, ?, ?)")) {
                ps.setInt(1, utilisateurId);
                ps.setInt(2, contactId);
                ps.setString(3, java.time.LocalDateTime.now().toString());
                return ps.executeUpdate() > 0;
            }
        }
    }

    @Override
    public void supprimerContact(int utilisateurId, int contactId) throws SQLException {
        if (utilisateurId <= 0 || contactId <= 0 || utilisateurId == contactId) {
            throw new SQLException("Invalid contact relationship.");
        }
        try (Connection con = DatabaseConnection.seConnecter()) {
            if (con == null) {
                throw new SQLException("Unable to connect to the contacts database.");
            }
            try (PreparedStatement ps = con.prepareStatement(
                    "DELETE FROM contact WHERE utilisateur_id = ? AND contact_id = ?")) {
                ps.setInt(1, utilisateurId);
                ps.setInt(2, contactId);
                ps.executeUpdate();
            }
        }
    }

    @Override
    public List<ContactInfo> afficherContacts(int utilisateurId) throws SQLException {
        if (utilisateurId <= 0) {
            throw new SQLException("Invalid user ID.");
        }
        try (Connection con = DatabaseConnection.seConnecter()) {
            if (con == null) {
                throw new SQLException("Unable to connect to the contacts database.");
            }
            return afficherContacts(con, utilisateurId);
        }
    }

    List<ContactInfo> afficherContacts(Connection con, int utilisateurId)
            throws SQLException {
        List<ContactInfo> contacts = new ArrayList<>();
        try (PreparedStatement ps = con.prepareStatement(
                "SELECT u.id, u.nom FROM contact c "
                        + "JOIN utilisateur u ON u.id = c.contact_id "
                        + "WHERE c.utilisateur_id = ? ORDER BY u.nom, u.id")) {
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
    public boolean estContact(int utilisateurId, int contactId) throws SQLException {
        if (utilisateurId <= 0 || contactId <= 0 || utilisateurId == contactId) {
            return false;
        }
        try (Connection con = DatabaseConnection.seConnecter()) {
            if (con == null) {
                throw new SQLException("Unable to connect to the contacts database.");
            }
            try (PreparedStatement ps = con.prepareStatement(
                    "SELECT 1 FROM contact "
                            + "WHERE utilisateur_id = ? AND contact_id = ?")) {
                ps.setInt(1, utilisateurId);
                ps.setInt(2, contactId);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next();
                }
            }
        }
    }

    // Transforme une ligne de la table en objet Utilisateur.
    private Utilisateur creerUtilisateur(ResultSet rs) throws Exception {
        int id = rs.getInt("id");
        String nom = rs.getString("nom");
        String email = rs.getString("email");
        String telephone = rs.getString("telephone");
        String photoProfil = rs.getString("photo_profil");
        String motdepasse = rs.getString("motdepasse");
        String statut = rs.getString("statut");

        return new Utilisateur(
                id,
                nom,
                email,
                telephone,
                photoProfil,
                motdepasse,
                StatutUtilisateur.valueOf(statut)
        );
    }

    private static String normalizePhone(String telephone) {
        if (telephone == null || telephone.isBlank()) {
            return null;
        }
        String normalized = telephone.trim()
                .replaceAll("[\\s().-]", "");
        if (normalized.startsWith("00")) {
            normalized = "+" + normalized.substring(2);
        }
        if (!normalized.matches("\\+?[0-9]{7,15}")) {
            throw new IllegalArgumentException(
                    "Phone number must use an international format.");
        }
        return normalized;
    }

    private static String blankToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
