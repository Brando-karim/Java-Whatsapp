
package com.whatsapp.DAO;

import com.whatsapp.model.Message;

import java.util.List;

public interface IMessageDAO {

    boolean ajouter(Message m, int conversationId);

    Message rechercher(int id);

    List<Message> afficherParConversation(int conversationId);

    List<Message> afficherMessagesNonLus(int utilisateurId);

    void marquerCommeLus(int conversationId, int utilisateurId);

    void supprimer(int id);
}
