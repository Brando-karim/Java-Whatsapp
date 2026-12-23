
package com.whatsapp;

import com.whatsapp.DAO.CreationTables;
import com.whatsapp.DAO.DatabaseConnection;
import com.whatsapp.DAO.UtilisateurDAOImpl;
import com.whatsapp.model.StatutUtilisateur;
import com.whatsapp.model.Utilisateur;

import java.sql.Connection;

public class TestConnexion {

    public static void main(String[] args) throws Exception {

        // 1. Tester la connexion à la base
        try (Connection connexion = DatabaseConnection.seConnecter()) {
            if (connexion == null) {
                System.out.println("Connexion ECHOUEE");
                return;
            }

            System.out.println("Connexion OK");

        } catch (Exception e) {
            e.printStackTrace();
            return;
        }

        // 2. Créer les tables
        CreationTables.creerTables();

        // 3. Rechercher Alice avant de l'ajouter
        UtilisateurDAOImpl dao = new UtilisateurDAOImpl();

        Utilisateur relu = dao.rechercherParEmail("alice@mail.com");

        // 4. Ajouter Alice uniquement si elle n'existe pas
        if (relu == null) {
            Utilisateur u = new Utilisateur(
                    0,
                    "Alice",
                    "alice@mail.com",
                    "1234",
                    StatutUtilisateur.DECONNECTE);

            dao.ajouter(u);
            relu = dao.rechercherParEmail("alice@mail.com");
        }

        if (relu != null) {
            System.out.println("Utilisateur trouvé : "
                    + relu.getNom() + " / " + relu.getEmail());
        } else {
            System.out.println("Utilisateur introuvable.");
        }
    }
}
