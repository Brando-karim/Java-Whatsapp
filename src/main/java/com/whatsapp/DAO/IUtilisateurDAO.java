package com.whatsapp.DAO;

import com.whatsapp.model.ContactInfo;
import com.whatsapp.model.Utilisateur;

import java.sql.SQLException;
import java.util.List;

public interface IUtilisateurDAO {
    void ajouter(Utilisateur u) throws SQLException;
    Utilisateur rechercher(int id);
    List<Utilisateur> afficher();
    void modifier(Utilisateur u);
    void modifierProfil(
            int utilisateurId,
            String nom,
            String telephone,
            String photoProfil) throws SQLException;
    void supprimer(int id);
    Utilisateur rechercherParEmail(String email);
    Utilisateur rechercherParTelephone(String telephone);
    List<ContactInfo> afficherContactsExcluant(int utilisateurId) throws SQLException;
    ContactInfo rechercherContactExcluant(int utilisateurId, int contactId) throws SQLException;
    boolean ajouterContact(int utilisateurId, int contactId) throws SQLException;
    void supprimerContact(int utilisateurId, int contactId) throws SQLException;
    List<ContactInfo> afficherContacts(int utilisateurId) throws SQLException;
    boolean estContact(int utilisateurId, int contactId) throws SQLException;
}
