package com.whatsapp;

import com.whatsapp.database.CreationTables;
import com.whatsapp.database.DatabaseConnection;
import com.whatsapp.database.UtilisateurDAOImpl;
import com.whatsapp.model.StatutUtilisateur;
import com.whatsapp.model.Utilisateur;

public class TestConnexion {
    public static void main(String[] args) {

        // 1. Test de la connexion
        if (DatabaseConnection.seConnecter() != null) {
            System.out.println("Connexion OK");
        } else {
            System.out.println("Connexion ECHOUEE");
            return;
        }
        DatabaseConnection.seDeconnecter();

        // 2. Creation des tables
        CreationTables.creerTables();

        // 3. Ajouter puis relire un utilisateur
        UtilisateurDAOImpl dao = new UtilisateurDAOImpl();
        Utilisateur u = new Utilisateur(0, "Alice", "alice@mail.com", "1234", StatutUtilisateur.DECONNECTE);
        dao.ajouter(u);
        System.out.println("Id donne par la base : " + u.getId());

        Utilisateur relu = dao.rechercherParEmail("alice@mail.com");
        System.out.println("Relu : " + relu.getNom() + " / " + relu.getEmail());
    }
}