package com.whatsapp.database;

import com.whatsapp.model.StatutUtilisateur;
import com.whatsapp.model.Utilisateur;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

public class UtilisateurDAOImpl implements IUtilisateurDAO {

        @Override
        public void ajouter(Utilisateur u) {
                String sql = "INSERT INTO utilisateur (nom, email, motdepasse, statut) VALUES (?, ?, ?, ?)";
                Connection con = DatabaseConnection.seConnecter();
                try {
                        PreparedStatement ps = con.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
                        ps.setString(1, u.getNom());
                        ps.setString(2, u.getEmail());
                        ps.setString(3, u.getMotdepasse());
                        ps.setString(4, u.getStatut().name());
                        ps.executeUpdate();

                        // on recupere l'id donne par la base
                        ResultSet rs = ps.getGeneratedKeys();
                        if (rs.next()) {
                                u.setId(rs.getInt(1));
                        }
                } catch (Exception e) {
                        e.printStackTrace();
                }
                DatabaseConnection.seDeconnecter();
        }

        @Override
        public Utilisateur rechercher(int id) {
                String sql = "SELECT id, nom, email, motdepasse, statut FROM utilisateur WHERE id = ?";
                Utilisateur u = null;
                Connection con = DatabaseConnection.seConnecter();
                try {
                        PreparedStatement ps = con.prepareStatement(sql);
                        ps.setInt(1, id);
                        ResultSet rs = ps.executeQuery();
                        if (rs.next()) {
                                u = creerUtilisateur(rs);
                        }
                } catch (Exception e) {
                        e.printStackTrace();
                }
                DatabaseConnection.seDeconnecter();
                return u;
        }

        @Override
        public List<Utilisateur> afficher() {
                String sql = "SELECT id, nom, email, motdepasse, statut FROM utilisateur";
                List<Utilisateur> result = new ArrayList<>();
                Connection con = DatabaseConnection.seConnecter();
                try {
                        PreparedStatement ps = con.prepareStatement(sql);
                        ResultSet rs = ps.executeQuery();
                        while (rs.next()) {
                                result.add(creerUtilisateur(rs));
                        }
                } catch (Exception e) {
                        e.printStackTrace();
                }
                DatabaseConnection.seDeconnecter();
                return result;
        }

        @Override
        public void modifier(Utilisateur u) {
                String sql = "UPDATE utilisateur SET nom = ?, email = ?, motdepasse = ?, statut = ? WHERE id = ?";
                Connection con = DatabaseConnection.seConnecter();
                try {
                        PreparedStatement ps = con.prepareStatement(sql);
                        ps.setString(1, u.getNom());
                        ps.setString(2, u.getEmail());
                        ps.setString(3, u.getMotdepasse());
                        ps.setString(4, u.getStatut().name());
                        ps.setInt(5, u.getId());
                        ps.executeUpdate();
                } catch (Exception e) {
                        e.printStackTrace();
                }
                DatabaseConnection.seDeconnecter();
        }

        @Override
        public void supprimer(int id) {
                String sql = "DELETE FROM utilisateur WHERE id = ?";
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

        @Override
        public Utilisateur rechercherParEmail(String email) {
                String sql = "SELECT id, nom, email, motdepasse, statut FROM utilisateur WHERE email = ?";
                Utilisateur u = null;
                Connection con = DatabaseConnection.seConnecter();
                try {
                        PreparedStatement ps = con.prepareStatement(sql);
                        ps.setString(1, email);
                        ResultSet rs = ps.executeQuery();
                        if (rs.next()) {
                                u = creerUtilisateur(rs);
                        }
                } catch (Exception e) {
                        e.printStackTrace();
                }
                DatabaseConnection.seDeconnecter();
                return u;
        }

        // transforme une ligne de la table en objet Utilisateur
        private Utilisateur creerUtilisateur(ResultSet rs) throws Exception {
                int id = rs.getInt("id");
                String nom = rs.getString("nom");
                String email = rs.getString("email");
                String motdepasse = rs.getString("motdepasse");
                String statut = rs.getString("statut");
                return new Utilisateur(id, nom, email, motdepasse, StatutUtilisateur.valueOf(statut));
        }
}
