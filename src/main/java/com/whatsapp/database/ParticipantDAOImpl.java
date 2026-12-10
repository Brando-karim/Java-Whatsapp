package com.whatsapp.database;

import com.whatsapp.model.Participant;
import com.whatsapp.model.StatutUtilisateur;
import com.whatsapp.model.Utilisateur;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

public class ParticipantDAOImpl implements IParticipantDAO {

    @Override
    public void ajouter(Participant p, int groupeId) {
        String sql = "INSERT INTO participant (conversation_id, utilisateur_id, dateAdhesion, role) VALUES (?, ?, ?, ?)";
        Connection con = DatabaseConnection.seConnecter();
        try {
            PreparedStatement ps = con.prepareStatement(sql);
            ps.setInt(1, groupeId);
            ps.setInt(2, p.getUtilisateur().getId());
            ps.setString(3, p.getDateAdhesion().toString());
            ps.setString(4, p.getRole());
            ps.executeUpdate();
        } catch (Exception e) {
            e.printStackTrace();
        }
        DatabaseConnection.seDeconnecter();
    }

    @Override
    public List<Participant> afficherParGroupe(int groupeId) {
        String sql = "SELECT p.dateAdhesion, p.role, u.id, u.nom, u.email, u.motdepasse, u.statut "
                + "FROM participant p JOIN utilisateur u ON u.id = p.utilisateur_id "
                + "WHERE p.conversation_id = ? ORDER BY p.rowid";
        List<Participant> result = new ArrayList<>();
        Connection con = DatabaseConnection.seConnecter();
        try {
            PreparedStatement ps = con.prepareStatement(sql);
            ps.setInt(1, groupeId);
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                Utilisateur u = new Utilisateur(
                        rs.getInt("id"),
                        rs.getString("nom"),
                        rs.getString("email"),
                        rs.getString("motdepasse"),
                        StatutUtilisateur.valueOf(rs.getString("statut")));
                LocalDateTime date = LocalDateTime.parse(rs.getString("dateAdhesion"));
                result.add(new Participant(u, date, rs.getString("role")));
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        DatabaseConnection.seDeconnecter();
        return result;
    }

    @Override
    public void supprimer(int groupeId, int utilisateurId) {
        String sql = "DELETE FROM participant WHERE conversation_id = ? AND utilisateur_id = ?";
        Connection con = DatabaseConnection.seConnecter();
        try {
            PreparedStatement ps = con.prepareStatement(sql);
            ps.setInt(1, groupeId);
            ps.setInt(2, utilisateurId);
            ps.executeUpdate();
        } catch (Exception e) {
            e.printStackTrace();
        }
        DatabaseConnection.seDeconnecter();
    }
}
