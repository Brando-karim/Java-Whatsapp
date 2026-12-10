package com.whatsapp.database;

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

    // on recupere le message ET son expediteur en une seule requete
    private static final String SELECT_MESSAGE =
            "SELECT m.id, m.type, m.contenu, m.cheminAudio, m.duree, m.dateEnvoi, "
                    + "u.id AS expediteur_id, u.nom, u.email, u.motdepasse, u.statut "
                    + "FROM message m JOIN utilisateur u ON u.id = m.expediteur_id ";

    @Override
    public void ajouter(Message m, int conversationId) {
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

        Connection con = DatabaseConnection.seConnecter();
        try {
            PreparedStatement ps = con.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            ps.setInt(1, conversationId);
            ps.setInt(2, m.getExpediteur().getId());
            ps.setString(3, type);
            ps.setString(4, m.getContenu());
            ps.setString(5, cheminAudio);
            ps.setInt(6, duree);
            ps.setString(7, m.getDateEnvoi().toString());
            ps.executeUpdate();

            ResultSet rs = ps.getGeneratedKeys();
            if (rs.next()) {
                m.setId(rs.getInt(1));
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        DatabaseConnection.seDeconnecter();
    }

    @Override
    public Message rechercher(int id) {
        String sql = SELECT_MESSAGE + "WHERE m.id = ?";
        Message m = null;
        Connection con = DatabaseConnection.seConnecter();
        try {
            PreparedStatement ps = con.prepareStatement(sql);
            ps.setInt(1, id);
            ResultSet rs = ps.executeQuery();
            if (rs.next()) {
                m = creerMessage(rs);
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        DatabaseConnection.seDeconnecter();
        return m;
    }

    @Override
    public List<Message> afficherParConversation(int conversationId) {
        String sql = SELECT_MESSAGE + "WHERE m.conversation_id = ? ORDER BY m.dateEnvoi, m.id";
        List<Message> result = new ArrayList<>();
        Connection con = DatabaseConnection.seConnecter();
        try {
            PreparedStatement ps = con.prepareStatement(sql);
            ps.setInt(1, conversationId);
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                result.add(creerMessage(rs));
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        DatabaseConnection.seDeconnecter();
        return result;
    }

    @Override
    public void supprimer(int id) {
        String sqlFichiers = "DELETE FROM fichier WHERE message_id = ?";
        String sql = "DELETE FROM message WHERE id = ?";
        Connection con = DatabaseConnection.seConnecter();
        try {
            PreparedStatement ps1 = con.prepareStatement(sqlFichiers);
            ps1.setInt(1, id);
            ps1.executeUpdate();

            PreparedStatement ps2 = con.prepareStatement(sql);
            ps2.setInt(1, id);
            ps2.executeUpdate();
        } catch (Exception e) {
            e.printStackTrace();
        }
        DatabaseConnection.seDeconnecter();
    }

    // transforme une ligne de la requete en MessageNormal ou MessageVocal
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
            return new MessageVocal(id, contenu, dateEnvoi, expediteur,
                    rs.getString("cheminAudio"), rs.getInt("duree"));
        }
        return new MessageNormal(id, contenu, dateEnvoi, expediteur);
    }
}
