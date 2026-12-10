package com.whatsapp.database;

import com.whatsapp.model.Fichier;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

public class FichierDAOImpl implements IFichierDAO {

    @Override
    public void ajouter(Fichier f, int messageId) {
        String sql = "INSERT INTO fichier (message_id, nom, chemin, format, taille) VALUES (?, ?, ?, ?, ?)";
        Connection con = DatabaseConnection.seConnecter();
        try {
            PreparedStatement ps = con.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            ps.setInt(1, messageId);
            ps.setString(2, f.getNom());
            ps.setString(3, f.getChemin());
            ps.setString(4, f.getFormat());
            ps.setDouble(5, f.getTaille());
            ps.executeUpdate();

            ResultSet rs = ps.getGeneratedKeys();
            if (rs.next()) {
                f.setId(rs.getInt(1));
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        DatabaseConnection.seDeconnecter();
    }

    @Override
    public Fichier rechercher(int id) {
        String sql = "SELECT id, nom, chemin, format, taille FROM fichier WHERE id = ?";
        Fichier f = null;
        Connection con = DatabaseConnection.seConnecter();
        try {
            PreparedStatement ps = con.prepareStatement(sql);
            ps.setInt(1, id);
            ResultSet rs = ps.executeQuery();
            if (rs.next()) {
                f = new Fichier(rs.getInt("id"), rs.getString("nom"), rs.getString("chemin"),
                        rs.getString("format"), rs.getDouble("taille"));
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        DatabaseConnection.seDeconnecter();
        return f;
    }

    @Override
    public List<Fichier> afficherParMessage(int messageId) {
        String sql = "SELECT id, nom, chemin, format, taille FROM fichier WHERE message_id = ?";
        List<Fichier> result = new ArrayList<>();
        Connection con = DatabaseConnection.seConnecter();
        try {
            PreparedStatement ps = con.prepareStatement(sql);
            ps.setInt(1, messageId);
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                result.add(new Fichier(rs.getInt("id"), rs.getString("nom"), rs.getString("chemin"),
                        rs.getString("format"), rs.getDouble("taille")));
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        DatabaseConnection.seDeconnecter();
        return result;
    }

    @Override
    public void supprimer(int id) {
        String sql = "DELETE FROM fichier WHERE id = ?";
        Connection con = DatabaseConnection.seConnecter();
        try {
            PreparedStatement ps = con.prepareStatement(sql);
            ps.setInt(1, id);
            ps.executeUpdate();
        } catch (Exception e) {
            e.printStackTrace();
        }
        DatabaseConnection.seDeconnecter();
    }
}
