package com.whatsapp.DAO;

import com.whatsapp.model.Utilisateur;

import java.util.List;

public interface IUtilisateurDAO {
    void ajouter(Utilisateur u);
    Utilisateur rechercher(int id);
    List<Utilisateur> afficher();
    void modifier(Utilisateur u);
    void supprimer(int id);
    Utilisateur rechercherParEmail(String email);
}
