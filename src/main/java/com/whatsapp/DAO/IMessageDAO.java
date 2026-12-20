
package com.whatsapp.DAO;

import com.whatsapp.model.ChatMessageInfo;
import com.whatsapp.model.Message;

import java.sql.SQLException;
import java.util.List;

public interface IMessageDAO {

    boolean ajouter(Message m, int conversationId);

    Message rechercher(int id);

    List<Message> afficherParConversation(int conversationId);

    List<Message> afficherMessagesNonLus(int utilisateurId);

    void marquerCommeLus(int conversationId, int utilisateurId);

    void supprimer(int id);

    ChatMessageInfo enregistrerMessagePrive(
            int expediteurId,
            int destinataireId,
            String requestId,
            String contenu) throws SQLException;

    List<ChatMessageInfo> historiquePrivee(
            int utilisateurId,
            int contactId,
            int limit) throws SQLException;

    boolean marquerCommeLivre(int messageId, int destinataireId) throws SQLException;

    boolean marquerCommeLu(int messageId, int destinataireId) throws SQLException;
}
