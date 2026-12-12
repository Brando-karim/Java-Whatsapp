
package com.whatsapp.DAO;

import com.whatsapp.model.Message;
import com.whatsapp.model.MessageNormal;
import com.whatsapp.model.MessageVocal;
import com.whatsapp.model.StatutUtilisateur;
import com.whatsapp.model.Utilisateur;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

public class MessageDAOImpl implements IMessageDAO {

    private static final String SELECT_MESSAGE = "SELECT m.id, m.type, m.contenu, m.cheminAudio, m.duree, m.dateEnvoi, "
            + "u.id AS expediteur_id, u.nom, u.email, u.motdepasse, u.statut "
            + "FROM message m JOIN utilisateur u ON u.id = m.expediteur_id ";

    @Override
    public boolean ajouter(Message m, int conversationId) {

        String sql = "INSERT INTO message (conversation_id, expediteur_id, type, contenu, cheminAudio, duree, dateEnvoi) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?)";

        if (m.getDateEnvoi() == null) {
            m.envoyer();
        }

        String type = "NORMAL";
        String cheminAudio = null;
        int duree = 0;

        if (m instanceof MessageVocal) {
            MessageVocal v = (MessageVocal) m;
            type = "VOCAL";
            cheminAudio = v.getCheminAudio();
            duree = v.getDuree();
        }

        try (Connection con = DatabaseConnection.seConnecter()) {

            if (con == null) {
                System.out.println("Impossible de se connecter à SQLite.");
                return false;
            }

            try (PreparedStatement ps = con.prepareStatement(
                    sql, Statement.RETURN_GENERATED_KEYS)) {

                ps.setInt(1, conversationId);
                ps.setInt(2, m.getExpediteur().getId());
                ps.setString(3, type);
                ps.setString(4, m.getContenu());
                ps.setString(5, cheminAudio);
                ps.setInt(6, duree);
                ps.setString(7, m.getDateEnvoi().toString());

                ps.executeUpdate();

                try (ResultSet rs = ps.getGeneratedKeys()) {
                    if (rs.next()) {
                        m.setId(rs.getInt(1));
                        return true;
                    }

                    return false;
                }
            }

        } catch (Exception e) {
            e.printStackTrace();
        }
        return false;
    }

    @Override
    public Message rechercher(int id) {

        String sql = SELECT_MESSAGE + "WHERE m.id = ?";
        Message m = null;

        try (Connection con = DatabaseConnection.seConnecter()) {

            if (con == null)
                return null;

            try (PreparedStatement ps = con.prepareStatement(sql)) {

                ps.setInt(1, id);

                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        m = creerMessage(rs);
                    }
                }
            }

        } catch (Exception e) {
            e.printStackTrace();
        }

        return m;
    }

    @Override
    public List<Message> afficherParConversation(int conversationId) {

        String sql = SELECT_MESSAGE
                + "WHERE m.conversation_id = ? ORDER BY m.dateEnvoi, m.id";

        List<Message> result = new ArrayList<>();

        try (Connection con = DatabaseConnection.seConnecter()) {

            if (con == null)
                return result;

            try (PreparedStatement ps = con.prepareStatement(sql)) {

                ps.setInt(1, conversationId);

                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        result.add(creerMessage(rs));
                    }
                }
            }

        } catch (Exception e) {
            e.printStackTrace();
        }

        return result;
    }

    @Override
    public List<Message> afficherMessagesNonLus(int utilisateurId) {

        String sql = SELECT_MESSAGE
                + "JOIN participant p ON p.conversation_id = m.conversation_id "
                + "WHERE p.utilisateur_id = ? "
                + "AND m.expediteur_id <> ? "
                + "AND m.lu = 0 "
                + "ORDER BY m.dateEnvoi, m.id";

        List<Message> result = new ArrayList<>();

        try (Connection con = DatabaseConnection.seConnecter()) {

            if (con == null)
                return result;

            try (PreparedStatement ps = con.prepareStatement(sql)) {

                ps.setInt(1, utilisateurId);
                ps.setInt(2, utilisateurId);

                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        result.add(creerMessage(rs));
                    }
                }
            }

        } catch (Exception e) {
            e.printStackTrace();
        }

        return result;
    }

    @Override
    public void marquerCommeLus(int conversationId, int utilisateurId) {

        String sql = "UPDATE message SET lu = 1 "
                + "WHERE conversation_id = ? "
                + "AND expediteur_id <> ? "
                + "AND lu = 0";

        try (Connection con = DatabaseConnection.seConnecter()) {

            if (con == null)
                return;

            try (PreparedStatement ps = con.prepareStatement(sql)) {

                ps.setInt(1, conversationId);
                ps.setInt(2, utilisateurId);

                int lignes = ps.executeUpdate();

                System.out.println(lignes + " message(s) marqué(s) comme lu(s).");
            }

        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    @Override
    public void supprimer(int id) {

        String sqlFichiers = "DELETE FROM fichier WHERE message_id = ?";
        String sql = "DELETE FROM message WHERE id = ?";

        try (Connection con = DatabaseConnection.seConnecter()) {

            if (con == null)
                return;

            // Supprimer d'abord les fichiers associés.
            try (PreparedStatement ps1 = con.prepareStatement(sqlFichiers)) {

                ps1.setInt(1, id);
                ps1.executeUpdate();
            }

            // Puis supprimer le message.
            try (PreparedStatement ps2 = con.prepareStatement(sql)) {

                ps2.setInt(1, id);
                ps2.executeUpdate();
            }

        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    // Transforme une ligne SQL en MessageNormal ou MessageVocal.
    private Message creerMessage(ResultSet rs) throws Exception {

        Utilisateur expediteur = new Utilisateur(
                rs.getInt("expediteur_id"),
                rs.getString("nom"),
                rs.getString("email"),
                rs.getString("motdepasse"),
                StatutUtilisateur.valueOf(rs.getString("statut")));

        int id = rs.getInt("id");
        String contenu = rs.getString("contenu");
        LocalDateTime dateEnvoi = LocalDateTime.parse(rs.getString("dateEnvoi"));

        if (rs.getString("type").equals("VOCAL")) {

            return new MessageVocal(
                    id,
                    contenu,
                    dateEnvoi,
                    expediteur,
                    rs.getString("cheminAudio"),
                    rs.getInt("duree"));
        }

        return new MessageNormal(
                id,
                contenu,
                dateEnvoi,
                expediteur);
    }
}
