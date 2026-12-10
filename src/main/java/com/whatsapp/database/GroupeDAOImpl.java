package com.whatsapp.database;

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

    // Les membres deja ajoutes dans le groupe (ex: le createur en "admin") sont enregistres aussi
    @Override
    public void ajouter(Groupe g) {
        String sql = "INSERT INTO conversation (type, dateCreation, nom, description) VALUES ('GROUPE', ?, ?, ?)";
        String sqlParticipant = "INSERT INTO participant (conversation_id, utilisateur_id, dateAdhesion, role) VALUES (?, ?, ?, ?)";

        Connection con = DatabaseConnection.seConnecter();
        try {
            PreparedStatement ps = con.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, g.getDateCreation().toString());
            ps.setString(2, g.getNom());
            ps.setString(3, g.getDescription());
            ps.executeUpdate();

            ResultSet rs = ps.getGeneratedKeys();
            if (rs.next()) {
                g.setId(rs.getInt(1));
            }

            for (Participant p : g.getMembres()) {
                PreparedStatement ps2 = con.prepareStatement(sqlParticipant);
                ps2.setInt(1, g.getId());
                ps2.setInt(2, p.getUtilisateur().getId());
                ps2.setString(3, p.getDateAdhesion().toString());
                ps2.setString(4, p.getRole());
                ps2.executeUpdate();
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        DatabaseConnection.seDeconnecter();
    }

    @Override
    public Groupe rechercher(int id) {
        String sql = "SELECT dateCreation, nom, description FROM conversation WHERE id = ? AND type = 'GROUPE'";
        Groupe g = null;
        Connection con = DatabaseConnection.seConnecter();
        try {
            PreparedStatement ps = con.prepareStatement(sql);
            ps.setInt(1, id);
            ResultSet rs = ps.executeQuery();
            if (rs.next()) {
                LocalDateTime date = LocalDateTime.parse(rs.getString("dateCreation"));
                g = new Groupe(id, date, rs.getString("nom"), rs.getString("description"));
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        DatabaseConnection.seDeconnecter();

        // on charge les membres (apres la deconnexion, car ParticipantDAOImpl se reconnecte)
        if (g != null) {
            g.getMembres().addAll(new ParticipantDAOImpl().afficherParGroupe(id));
        }
        return g;
    }

    @Override
    public List<Groupe> afficher() {
        String sql = "SELECT id FROM conversation WHERE type = 'GROUPE'";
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
        String sql = "UPDATE conversation SET nom = ?, description = ? WHERE id = ?";
        Connection con = DatabaseConnection.seConnecter();
        try {
            PreparedStatement ps = con.prepareStatement(sql);
            ps.setString(1, g.getNom());
            ps.setString(2, g.getDescription());
            ps.setInt(3, g.getId());
            ps.executeUpdate();
        } catch (Exception e) {
            e.printStackTrace();
        }
        DatabaseConnection.seDeconnecter();
    }

    @Override
    public void supprimer(int id) {
        // meme chose que pour une conversation : messages, participants, puis le groupe
        new ConversationDAOImpl().supprimer(id);
    }
}
