package com.whatsapp.database;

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

    // Pour un groupe, utiliser GroupeDAOImpl. Ici : conversation privee seulement.
    @Override
    public void ajouter(Conversation c) {
        if (!(c instanceof ConversationPrivee)) {
            System.out.println("Pour un groupe, utilise GroupeDAOImpl.ajouter()");
            return;
        }
        ConversationPrivee cp = (ConversationPrivee) c;

        String sql = "INSERT INTO conversation (type, dateCreation) VALUES ('PRIVEE', ?)";
        String sqlParticipant = "INSERT INTO participant (conversation_id, utilisateur_id, dateAdhesion, role) VALUES (?, ?, ?, ?)";

        Connection con = DatabaseConnection.seConnecter();
        try {
            PreparedStatement ps = con.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, c.getDateCreation().toString());
            ps.executeUpdate();

            ResultSet rs = ps.getGeneratedKeys();
            if (rs.next()) {
                c.setId(rs.getInt(1));
            }

            // on ajoute les deux utilisateurs dans la table participant
            PreparedStatement ps2 = con.prepareStatement(sqlParticipant);
            ps2.setInt(1, c.getId());
            ps2.setInt(2, cp.getUtilisateur1().getId());
            ps2.setString(3, LocalDateTime.now().toString());
            ps2.setString(4, "membre");
            ps2.executeUpdate();

            ps2.setInt(2, cp.getUtilisateur2().getId());
            ps2.executeUpdate();
        } catch (Exception e) {
            e.printStackTrace();
        }
        DatabaseConnection.seDeconnecter();
    }

    @Override
    public Conversation rechercher(int id) {
        String sql = "SELECT type, dateCreation, nom, description FROM conversation WHERE id = ?";
        String type = null;
        String date = null;
        String nom = null;
        String description = null;

        Connection con = DatabaseConnection.seConnecter();
        try {
            PreparedStatement ps = con.prepareStatement(sql);
            ps.setInt(1, id);
            ResultSet rs = ps.executeQuery();
            if (rs.next()) {
                type = rs.getString("type");
                date = rs.getString("dateCreation");
                nom = rs.getString("nom");
                description = rs.getString("description");
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        DatabaseConnection.seDeconnecter();

        if (type == null) {
            return null; // conversation introuvable
        }

        LocalDateTime dateCreation = LocalDateTime.parse(date);

        if (type.equals("PRIVEE")) {
            // les 2 utilisateurs sont dans la table participant
            List<Participant> participants = new ParticipantDAOImpl().afficherParGroupe(id);
            if (participants.size() < 2) {
                return null;
            }
            return new ConversationPrivee(id, dateCreation,
                    participants.get(0).getUtilisateur(), participants.get(1).getUtilisateur());
        }

        // groupe : les membres sont charges par GroupeDAOImpl.rechercher()
        return new Groupe(id, dateCreation, nom, description);
    }

    @Override
    public List<Conversation> afficher() {
        String sql = "SELECT id FROM conversation";
        List<Integer> ids = new ArrayList<>();
        Connection con = DatabaseConnection.seConnecter();
        try {
            PreparedStatement ps = con.prepareStatement(sql);
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                ids.add(rs.getInt("id"));
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        DatabaseConnection.seDeconnecter();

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
        String sql = "SELECT c.id FROM conversation c "
                + "JOIN participant p ON p.conversation_id = c.id "
                + "WHERE p.utilisateur_id = ? ORDER BY c.dateCreation DESC";
        List<Integer> ids = new ArrayList<>();
        Connection con = DatabaseConnection.seConnecter();
        try {
            PreparedStatement ps = con.prepareStatement(sql);
            ps.setInt(1, utilisateurId);
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                ids.add(rs.getInt("id"));
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        DatabaseConnection.seDeconnecter();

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
        // on supprime d'abord tout ce qui depend de la conversation
        String sqlFichiers = "DELETE FROM fichier WHERE message_id IN (SELECT id FROM message WHERE conversation_id = ?)";
        String sqlMessages = "DELETE FROM message WHERE conversation_id = ?";
        String sqlParticipants = "DELETE FROM participant WHERE conversation_id = ?";
        String sqlConversation = "DELETE FROM conversation WHERE id = ?";

        Connection con = DatabaseConnection.seConnecter();
        try {
            PreparedStatement ps1 = con.prepareStatement(sqlFichiers);
            ps1.setInt(1, id);
            ps1.executeUpdate();

            PreparedStatement ps2 = con.prepareStatement(sqlMessages);
            ps2.setInt(1, id);
            ps2.executeUpdate();

            PreparedStatement ps3 = con.prepareStatement(sqlParticipants);
            ps3.setInt(1, id);
            ps3.executeUpdate();

            PreparedStatement ps4 = con.prepareStatement(sqlConversation);
            ps4.setInt(1, id);
            ps4.executeUpdate();
        } catch (Exception e) {
            e.printStackTrace();
        }
        DatabaseConnection.seDeconnecter();
    }
}
