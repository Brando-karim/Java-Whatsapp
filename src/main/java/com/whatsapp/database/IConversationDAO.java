package com.whatsapp.database;

import com.whatsapp.model.Conversation;

import java.util.List;

public interface IConversationDAO {
    void ajouter(Conversation c);
    Conversation rechercher(int id);
    List<Conversation> afficher();
    List<Conversation> afficherParUtilisateur(int utilisateurId);
    void supprimer(int id);
}
