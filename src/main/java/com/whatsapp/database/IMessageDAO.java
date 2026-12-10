package com.whatsapp.database;

import com.whatsapp.model.Message;

import java.util.List;

public interface IMessageDAO {
    void ajouter(Message m, int conversationId);
    Message rechercher(int id);
    List<Message> afficherParConversation(int conversationId);
    void supprimer(int id);
}
