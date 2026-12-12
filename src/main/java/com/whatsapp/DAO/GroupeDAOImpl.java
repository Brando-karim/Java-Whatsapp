
package com.whatsapp.DAO;

import com.whatsapp.model.Groupe;
import com.whatsapp.model.Participant;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

public class GroupeDAOImpl implements IGroupeDAO {

    @Override
    public void ajouter(Groupe g) {
        String sql = "INSERT INTO conversation "
                + "(type, dateCreation, nom, description) "
                + "VALUES ('GROUPE', ?, ?, ?)";

        String sqlParticipant = "INSERT INTO participant "
                + "(conversation_id, utilisateur_id, dateAdhesion, role) "
                + "VALUES (?, ?, ?, ?)";

        try (Connection con = DatabaseConnection.seConnecter()) {
            if (con == null) {
                System.out.println("Connexion à la base impossible.");
                return;
            }

            con.setAutoCommit(false);

            try {
                // Création du groupe
                try (PreparedStatement ps = con.prepareStatement(
                        sql, Statement.RETURN_GENERATED_KEYS)) {

                    ps.setString(1, g.getDateCreation().toString());
                    ps.setString(2, g.getNom());
                    ps.setString(3, g.getDescription());
                    ps.executeUpdate();

                    try (ResultSet rs = ps.getGeneratedKeys()) {
                        if (rs.next()) {
                            g.setId(rs.getInt(1));
                        } else {
                            throw new Exception(
                                    "Impossible de récupérer l'identifiant du groupe."
                            );
                        }
                    }
                }

                // Ajout des membres
                try (PreparedStatement ps = con.prepareStatement(sqlParticipant)) {
                    for (Participant p : g.getMembres()) {
                        ps.setInt(1, g.getId());
                        ps.setInt(2, p.getUtilisateur().getId());
                        ps.setString(3, p.getDateAdhesion().toString());
                        ps.setString(4, p.getRole());
                        ps.executeUpdate();
                    }
                }

                con.commit();

            } catch (Exception e) {
                con.rollback();
                throw e;
            }

        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    @Override
    public Groupe rechercher(int id) {
        String sql = "SELECT dateCreation, nom, description "
                + "FROM conversation WHERE id = ? AND type = 'GROUPE'";

        Groupe g = null;

        try (Connection con = DatabaseConnection.seConnecter()) {
            if (con == null) {
                System.out.println("Connexion à la base impossible.");
                return null;
            }

            try (PreparedStatement ps = con.prepareStatement(sql)) {
                ps.setInt(1, id);

                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        LocalDateTime date = LocalDateTime.parse(
                                rs.getString("dateCreation")
                        );

                        g = new Groupe(
                                id,
                                date,
                                rs.getString("nom"),
                                rs.getString("description")
                        );
                    }
                }
            }

        } catch (Exception e) {
            e.printStackTrace();
        }

        // Charger les membres après la fermeture de la connexion.
        if (g != null) {
            g.getMembres().addAll(
                    new ParticipantDAOImpl().afficherParGroupe(id)
            );
        }

        return g;
    }

    @Override
    public List<Groupe> afficher() {
        String sql = "SELECT id FROM conversation WHERE type = 'GROUPE'";

        List<Integer> ids = new ArrayList<>();

        try (Connection con = DatabaseConnection.seConnecter()) {
            if (con == null) {
                System.out.println("Connexion à la base impossible.");
                return new ArrayList<>();
            }

            try (PreparedStatement ps = con.prepareStatement(sql);
                 ResultSet rs = ps.executeQuery()) {

                while (rs.next()) {
                    ids.add(rs.getInt("id"));
                }
            }

        } catch (Exception e) {
            e.printStackTrace();
        }

        List<Groupe> result = new ArrayList<>();

        for (int id : ids) {
            Groupe g = rechercher(id);
            if (g != null) {
                result.add(g);
            }
        }

        return result;
    }

    @Override
    public void modifier(Groupe g) {
        String sql = "UPDATE conversation "
                + "SET nom = ?, description = ? WHERE id = ?";

        try (Connection con = DatabaseConnection.seConnecter()) {
            if (con == null) {
                System.out.println("Connexion à la base impossible.");
                return;
            }

            try (PreparedStatement ps = con.prepareStatement(sql)) {
                ps.setString(1, g.getNom());
                ps.setString(2, g.getDescription());
                ps.setInt(3, g.getId());
                ps.executeUpdate();
            }

        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    @Override
    public void supprimer(int id) {
        new ConversationDAOImpl().supprimer(id);
    }
}
