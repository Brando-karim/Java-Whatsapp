package com.whatsapp.DAO;

import com.whatsapp.model.ContactInfo;
import com.whatsapp.model.Utilisateur;

import java.sql.SQLException;
import java.util.List;

public interface IUtilisateurDAO {
    void ajouter(Utilisateur u);
    Utilisateur rechercher(int id);
    List<Utilisateur> afficher();
    void modifier(Utilisateur u);
    void supprimer(int id);
    Utilisateur rechercherParEmail(String email);
    List<ContactInfo> afficherContactsExcluant(int utilisateurId) throws SQLException;
    ContactInfo rechercherContactExcluant(int utilisateurId, int contactId) throws SQLException;
}
