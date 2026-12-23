
package com.whatsapp.DAO;

import com.whatsapp.model.Conversation;
import com.whatsapp.model.ConversationPrivee;
import com.whatsapp.model.Groupe;
import com.whatsapp.model.Participant;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

public class ConversationDAOImpl implements IConversationDAO {

    @Override
    public void ajouter(Conversation c) {

        if (!(c instanceof ConversationPrivee)) {
            System.out.println(
                    "Pour un groupe, utilise GroupeDAOImpl.ajouter()");
            return;
        }

        ConversationPrivee cp = (ConversationPrivee) c;

        String sql = "INSERT INTO conversation (type, dateCreation) VALUES ('PRIVEE', ?)";

        String sqlParticipant =
                "INSERT INTO participant (conversation_id, utilisateur_id, dateAdhesion, role) "
                        + "VALUES (?, ?, ?, ?)";
        String sqlPair =
                "INSERT INTO private_conversation_pair "
                        + "(user1_id, user2_id, conversation_id) VALUES (?, ?, ?)";

        try (Connection con = DatabaseConnection.seConnecter()) {

            if (con == null) {
                System.out.println("Impossible de se connecter à SQLite.");
                return;
            }

            // Une transaction pour garantir la cohérence des insertions.
            con.setAutoCommit(false);

            try {

                // Création de la conversation.
                try (PreparedStatement ps = con.prepareStatement(
                        sql, Statement.RETURN_GENERATED_KEYS)) {

                    ps.setString(1, c.getDateCreation().toString());
                    ps.executeUpdate();

                    try (ResultSet rs = ps.getGeneratedKeys()) {
                        if (rs.next()) {
                            c.setId(rs.getInt(1));
                        } else {
                            throw new Exception(
                                    "Impossible de récupérer l'identifiant.");
                        }
                    }
                }

                // Ajout des deux participants.
                try (PreparedStatement ps = con.prepareStatement(sqlParticipant)) {

                    ps.setInt(1, c.getId());
                    ps.setInt(2, cp.getUtilisateur1().getId());
                    ps.setString(3, LocalDateTime.now().toString());
                    ps.setString(4, "membre");
                    ps.executeUpdate();

                    ps.setInt(2, cp.getUtilisateur2().getId());
                    ps.setString(3, LocalDateTime.now().toString());
                    ps.executeUpdate();
                }

                try (PreparedStatement ps = con.prepareStatement(sqlPair)) {
                    int user1 = cp.getUtilisateur1().getId();
                    int user2 = cp.getUtilisateur2().getId();
                    ps.setInt(1, Math.min(user1, user2));
                    ps.setInt(2, Math.max(user1, user2));
                    ps.setInt(3, c.getId());
                    ps.executeUpdate();
                }

                con.commit();

            } catch (Exception e) {

                con.rollback();
                e.printStackTrace();

            } finally {

                con.setAutoCommit(true);
            }

        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    @Override
    public Conversation rechercher(int id) {

        String sql =
                "SELECT type, dateCreation, nom, description "
                        + "FROM conversation WHERE id = ?";

        String type = null;
        String date = null;
        String nom = null;
        String description = null;

        try (Connection con = DatabaseConnection.seConnecter()) {

            if (con == null) return null;

            try (PreparedStatement ps = con.prepareStatement(sql)) {

                ps.setInt(1, id);

                try (ResultSet rs = ps.executeQuery()) {

                    if (rs.next()) {
                        type = rs.getString("type");
                        date = rs.getString("dateCreation");
                        nom = rs.getString("nom");
                        description = rs.getString("description");
                    }
                }
            }

        } catch (Exception e) {
            e.printStackTrace();
        }

        if (type == null) {
            return null;
        }

        LocalDateTime dateCreation = LocalDateTime.parse(date);

        if (type.equals("PRIVEE")) {

            List<Participant> participants =
                    new ParticipantDAOImpl().afficherParGroupe(id);

            if (participants.size() < 2) {
                return null;
            }

            return new ConversationPrivee(
                    id,
                    dateCreation,
                    participants.get(0).getUtilisateur(),
                    participants.get(1).getUtilisateur()
            );
        }

        return new Groupe(id, dateCreation, nom, description);
    }

    @Override
    public List<Conversation> afficher() {

        String sql = "SELECT id FROM conversation";
        List<Integer> ids = new ArrayList<>();

        try (Connection con = DatabaseConnection.seConnecter()) {

            if (con == null) return new ArrayList<>();

            try (PreparedStatement ps = con.prepareStatement(sql);
                 ResultSet rs = ps.executeQuery()) {

                while (rs.next()) {
                    ids.add(rs.getInt("id"));
                }
            }

        } catch (Exception e) {
            e.printStackTrace();
        }

        List<Conversation> result = new ArrayList<>();

        for (int id : ids) {
            Conversation c = rechercher(id);

            if (c != null) {
                result.add(c);
            }
        }

        return result;
    }

    @Override
    public List<Conversation> afficherParUtilisateur(int utilisateurId) {

        String sql =
                "SELECT c.id FROM conversation c "
                        + "JOIN participant p ON p.conversation_id = c.id "
                        + "WHERE p.utilisateur_id = ? ORDER BY c.dateCreation DESC";

        List<Integer> ids = new ArrayList<>();

        try (Connection con = DatabaseConnection.seConnecter()) {

            if (con == null) return new ArrayList<>();

            try (PreparedStatement ps = con.prepareStatement(sql)) {

                ps.setInt(1, utilisateurId);

                try (ResultSet rs = ps.executeQuery()) {

                    while (rs.next()) {
                        ids.add(rs.getInt("id"));
                    }
                }
            }

        } catch (Exception e) {
            e.printStackTrace();
        }

        List<Conversation> result = new ArrayList<>();

        for (int id : ids) {
            Conversation c = rechercher(id);

            if (c != null) {
                result.add(c);
            }
        }

        return result;
    }

    @Override
    public void supprimer(int id) {

        String sqlFichiers =
                "DELETE FROM fichier WHERE message_id IN "
                        + "(SELECT id FROM message WHERE conversation_id = ?)";

        String sqlMessages =
                "DELETE FROM message WHERE conversation_id = ?";

        String sqlParticipants =
                "DELETE FROM participant WHERE conversation_id = ?";

        String sqlConversation =
                "DELETE FROM conversation WHERE id = ?";
        String sqlPair =
                "DELETE FROM private_conversation_pair WHERE conversation_id = ?";

        try (Connection con = DatabaseConnection.seConnecter()) {

            if (con == null) return;

            con.setAutoCommit(false);

            try {

                try (PreparedStatement ps = con.prepareStatement(sqlFichiers)) {
                    ps.setInt(1, id);
                    ps.executeUpdate();
                }

                try (PreparedStatement ps = con.prepareStatement(sqlMessages)) {
                    ps.setInt(1, id);
                    ps.executeUpdate();
                }

                try (PreparedStatement ps = con.prepareStatement(sqlParticipants)) {
                    ps.setInt(1, id);
                    ps.executeUpdate();
                }

                try (PreparedStatement ps = con.prepareStatement(sqlConversation)) {
                    ps.setInt(1, id);
                    ps.executeUpdate();
                }

                try (PreparedStatement ps = con.prepareStatement(sqlPair)) {
                    ps.setInt(1, id);
                    ps.executeUpdate();
                }

                con.commit();

            } catch (Exception e) {

                con.rollback();
                e.printStackTrace();

            } finally {

                con.setAutoCommit(true);
            }

        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}
