
package com.whatsapp.DAO;

import com.whatsapp.model.ChatMessageInfo;
import com.whatsapp.model.Message;
import com.whatsapp.model.MessageDeliveryStatus;
import com.whatsapp.model.MessageNormal;
import com.whatsapp.model.MessageVocal;
import com.whatsapp.model.StatutUtilisateur;
import com.whatsapp.model.Utilisateur;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.sql.SQLException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class MessageDAOImpl implements IMessageDAO {

    private static final String SELECT_MESSAGE = "SELECT m.id, m.type, m.contenu, m.cheminAudio, m.duree, m.dateEnvoi, "
            + "u.id AS expediteur_id, u.nom, u.statut "
            + "FROM message m JOIN utilisateur u ON u.id = m.expediteur_id ";

    @Override
    public ChatMessageInfo enregistrerMessagePrive(
            int expediteurId,
            int destinataireId,
            String requestId,
            String contenu) throws SQLException {
        return enregistrerMessagePrive(expediteurId, destinataireId, requestId, contenu, null);
    }

    public ChatMessageInfo enregistrerMessagePrive(int expediteurId, int destinataireId,
            String requestId, String contenu, byte[] file) throws SQLException {
        if (expediteurId <= 0 || destinataireId <= 0 || expediteurId == destinataireId) {
            throw new SQLException("Invalid private-message participants.");
        }
        if (requestId == null || !requestId.matches("[A-Za-z0-9-]{1,64}")) {
            throw new SQLException("Invalid message request ID.");
        }
        if (contenu == null || contenu.isBlank()
                || contenu.getBytes(StandardCharsets.UTF_8).length > 64 * 1024) {
            throw new SQLException("Invalid message content.");
        }

        SQLException lastFailure = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            try (Connection con = DatabaseConnection.forWriteTransaction()) {
                if (con == null) {
                    throw new SQLException("Unable to connect to the message database.");
                }
                con.setAutoCommit(false);
                try {
                    ChatMessageInfo existing = findByRequestId(
                            con, expediteurId, requestId);
                    if (existing != null) {
                        if (existing.recipientId() != destinataireId
                                || !existing.content().equals(contenu)) {
                            throw new SQLException("Message request ID was reused.");
                        }
                        con.commit();
                        return new ChatMessageInfo(
                                existing.id(),
                                existing.conversationId(),
                                existing.senderId(),
                                existing.recipientId(),
                                existing.senderName(),
                                existing.content(),
                                existing.sentAt(),
                                existing.read(),
                                existing.deliveryStatus(),
                                true);
                    }

                    String expediteurNom = findUserName(con, expediteurId);
                    if (expediteurNom == null || findUserName(con, destinataireId) == null) {
                        throw new SQLException("Private-message participant does not exist.");
                    }

                    int conversationId = findPrivateConversationId(
                            con, expediteurId, destinataireId);
                    if (conversationId == -1) {
                        conversationId = createPrivateConversation(
                                con, expediteurId, destinataireId);
                    }

                    LocalDateTime sentAt = LocalDateTime.now();
                    String sql = "INSERT INTO message "
                            + "(conversation_id, expediteur_id, type, contenu, cheminAudio, "
                            + "duree, dateEnvoi, lu, client_request_id, delivery_status) "
                            + "VALUES (?, ?, 'NORMAL', ?, NULL, 0, ?, 0, ?, 'PERSISTED')";
                    int messageId;
                    try (PreparedStatement ps = con.prepareStatement(
                            sql, Statement.RETURN_GENERATED_KEYS)) {
                        ps.setInt(1, conversationId);
                        ps.setInt(2, expediteurId);
                        ps.setString(3, contenu);
                        ps.setString(4, sentAt.toString());
                        ps.setString(5, requestId);
                        ps.executeUpdate();
                        try (ResultSet keys = ps.getGeneratedKeys()) {
                            if (!keys.next()) {
                                throw new SQLException("SQLite did not return a message ID.");
                            }
                            messageId = keys.getInt(1);
                        }
                    }

                    if (file != null) FichierDAOImpl.store(con, messageId, expediteurId, contenu, file);
                    con.commit();
                    return new ChatMessageInfo(
                            messageId,
                            conversationId,
                            expediteurId,
                            destinataireId,
                            expediteurNom,
                            contenu,
                            sentAt,
                            false,
                            MessageDeliveryStatus.PERSISTED,
                            false);
                } catch (SQLException e) {
                    rollback(con, e);
                    if (isRetryable(e) && attempt < 2) {
                        lastFailure = e;
                        continue;
                    }
                    throw e;
                }
            }
        }
        throw new SQLException("Could not persist private message.", lastFailure);
    }

    @Override
    public List<ChatMessageInfo> historiquePrivee(
            int utilisateurId,
            int contactId,
            int limit) throws SQLException {
        if (utilisateurId <= 0 || contactId <= 0 || utilisateurId == contactId
                || limit < 1 || limit > 500) {
            throw new SQLException("Invalid private-history request.");
        }

        try (Connection con = DatabaseConnection.forWriteTransaction()) {
            if (con == null) {
                throw new SQLException("Unable to connect to the message database.");
            }
            con.setAutoCommit(false);
            try {
                int conversationId = findPrivateConversationId(con, utilisateurId, contactId);
                if (conversationId == -1) {
                    con.commit();
                    return List.of();
                }

                // Opening history preserves legacy behavior: all received unread
                // messages are marked read, regardless of the 500-message page size.
                String markRead = "UPDATE message SET lu = 1 "
                        + "WHERE conversation_id = ? AND expediteur_id = ? AND lu = 0 "
                        + "AND EXISTS (SELECT 1 FROM private_conversation_pair p "
                        + "WHERE p.conversation_id = message.conversation_id "
                        + "AND (p.user1_id = ? OR p.user2_id = ?))";
                try (PreparedStatement ps = con.prepareStatement(markRead)) {
                    ps.setInt(1, conversationId);
                    ps.setInt(2, contactId);
                    ps.setInt(3, utilisateurId);
                    ps.setInt(4, utilisateurId);
                    ps.executeUpdate();
                }

                // "Delivered" means the recipient successfully received the returned
                // history page, so only messages actually returned by this page are
                // promoted from PERSISTED. Repeated requests are idempotent.
                String markDelivered = "UPDATE message SET delivery_status = 'DELIVERED' "
                        + "WHERE conversation_id = ? "
                        + "AND expediteur_id = ? "
                        + "AND expediteur_id <> ? "
                        + "AND delivery_status = 'PERSISTED' "
                        + "AND id IN (SELECT id FROM message "
                        + "WHERE conversation_id = ? "
                        + "ORDER BY dateEnvoi DESC, id DESC LIMIT ?)";
                try (PreparedStatement ps = con.prepareStatement(markDelivered)) {
                    ps.setInt(1, conversationId);
                    ps.setInt(2, contactId);
                    ps.setInt(3, utilisateurId);
                    ps.setInt(4, conversationId);
                    ps.setInt(5, limit);
                    ps.executeUpdate();
                }

                String sql = "SELECT m.id, m.conversation_id, m.expediteur_id, "
                        + "CASE WHEN m.expediteur_id = ? THEN ? ELSE ? END AS destinataire_id, "
                        + "u.nom AS expediteur_nom, m.contenu, m.dateEnvoi, m.lu, "
                        + "m.delivery_status FROM message m "
                        + "JOIN utilisateur u ON u.id = m.expediteur_id "
                        + "WHERE m.conversation_id = ? "
                        + "ORDER BY m.dateEnvoi DESC, m.id DESC LIMIT ?";
                List<ChatMessageInfo> messages = new ArrayList<>();
                try (PreparedStatement ps = con.prepareStatement(sql)) {
                    ps.setInt(1, utilisateurId);
                    ps.setInt(2, contactId);
                    ps.setInt(3, utilisateurId);
                    ps.setInt(4, conversationId);
                    ps.setInt(5, limit);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            messages.add(readChatMessage(rs, false));
                        }
                    }
                }
                Collections.reverse(messages);
                con.commit();
                return messages;
            } catch (SQLException e) {
                rollback(con, e);
                throw e;
            }
        }
    }

    @Override
    public boolean marquerCommeLivre(int messageId, int destinataireId) throws SQLException {
        String sql = "UPDATE message SET delivery_status = 'DELIVERED' "
                + "WHERE id = ? AND expediteur_id <> ? "
                + "AND EXISTS (SELECT 1 FROM private_conversation_pair p "
                + "WHERE p.conversation_id = message.conversation_id "
                + "AND (p.user1_id = ? OR p.user2_id = ?))";
        try (Connection con = DatabaseConnection.seConnecter()) {
            if (con == null) {
                throw new SQLException("Unable to connect to the message database.");
            }
            try (PreparedStatement ps = con.prepareStatement(sql)) {
                ps.setInt(1, messageId);
                ps.setInt(2, destinataireId);
                ps.setInt(3, destinataireId);
                ps.setInt(4, destinataireId);
                if (ps.executeUpdate() == 1) {
                    return true;
                }
            }
            String alreadyDelivered = "SELECT 1 FROM message m "
                    + "JOIN private_conversation_pair p "
                    + "ON p.conversation_id = m.conversation_id "
                    + "WHERE m.id = ? AND m.expediteur_id <> ? "
                    + "AND m.delivery_status = 'DELIVERED' "
                    + "AND (p.user1_id = ? OR p.user2_id = ?)";
            try (PreparedStatement ps = con.prepareStatement(alreadyDelivered)) {
                ps.setInt(1, messageId);
                ps.setInt(2, destinataireId);
                ps.setInt(3, destinataireId);
                ps.setInt(4, destinataireId);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next();
                }
            }
        }
    }

    @Override
    public boolean marquerCommeLu(int messageId, int destinataireId) throws SQLException {
        String sql = "UPDATE message SET lu = 1 "
                + "WHERE id = ? AND expediteur_id <> ? "
                + "AND EXISTS (SELECT 1 FROM private_conversation_pair p "
                + "WHERE p.conversation_id = message.conversation_id "
                + "AND (p.user1_id = ? OR p.user2_id = ?))";
        try (Connection con = DatabaseConnection.seConnecter()) {
            if (con == null) {
                throw new SQLException("Unable to connect to the message database.");
            }
            try (PreparedStatement ps = con.prepareStatement(sql)) {
                ps.setInt(1, messageId);
                ps.setInt(2, destinataireId);
                ps.setInt(3, destinataireId);
                ps.setInt(4, destinataireId);
                if (ps.executeUpdate() == 1) {
                    return true;
                }
            }
            String alreadyRead = "SELECT 1 FROM message m "
                    + "JOIN private_conversation_pair p "
                    + "ON p.conversation_id = m.conversation_id "
                    + "WHERE m.id = ? AND m.expediteur_id <> ? AND m.lu = 1 "
                    + "AND (p.user1_id = ? OR p.user2_id = ?)";
            try (PreparedStatement ps = con.prepareStatement(alreadyRead)) {
                ps.setInt(1, messageId);
                ps.setInt(2, destinataireId);
                ps.setInt(3, destinataireId);
                ps.setInt(4, destinataireId);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next();
                }
            }
        }
    }

    private static ChatMessageInfo findByRequestId(
            Connection con,
            int senderId,
            String requestId) throws SQLException {
        String sql = "SELECT m.id, m.conversation_id, m.expediteur_id, "
                + "CASE WHEN p.user1_id = ? THEN p.user2_id ELSE p.user1_id END "
                + "AS destinataire_id, u.nom AS expediteur_nom, m.contenu, m.dateEnvoi, "
                + "m.lu, m.delivery_status FROM message m "
                + "JOIN utilisateur u ON u.id = m.expediteur_id "
                + "JOIN private_conversation_pair p ON p.conversation_id = m.conversation_id "
                + "WHERE m.expediteur_id = ? AND m.client_request_id = ?";
        try (PreparedStatement ps = con.prepareStatement(sql)) {
            ps.setInt(1, senderId);
            ps.setInt(2, senderId);
            ps.setString(3, requestId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? readChatMessage(rs, true) : null;
            }
        }
    }

    private static String findUserName(Connection con, int userId) throws SQLException {
        try (PreparedStatement ps = con.prepareStatement(
                "SELECT nom FROM utilisateur WHERE id = ?")) {
            ps.setInt(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    private static int findPrivateConversationId(
            Connection con,
            int userA,
            int userB) throws SQLException {
        String sql = "SELECT conversation_id FROM private_conversation_pair "
                + "WHERE user1_id = ? AND user2_id = ?";
        try (PreparedStatement ps = con.prepareStatement(sql)) {
            ps.setInt(1, Math.min(userA, userB));
            ps.setInt(2, Math.max(userA, userB));
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : -1;
            }
        }
    }

    private static int createPrivateConversation(
            Connection con,
            int userA,
            int userB) throws SQLException {
        LocalDateTime createdAt = LocalDateTime.now();
        int conversationId;
        try (PreparedStatement ps = con.prepareStatement(
                "INSERT INTO conversation (type, dateCreation) VALUES ('PRIVEE', ?)",
                Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, createdAt.toString());
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new SQLException("SQLite did not return a conversation ID.");
                }
                conversationId = keys.getInt(1);
            }
        }

        String participantSql = "INSERT INTO participant "
                + "(conversation_id, utilisateur_id, dateAdhesion, role) "
                + "VALUES (?, ?, ?, 'membre')";
        try (PreparedStatement ps = con.prepareStatement(participantSql)) {
            for (int userId : new int[] {userA, userB}) {
                ps.setInt(1, conversationId);
                ps.setInt(2, userId);
                ps.setString(3, createdAt.toString());
                ps.executeUpdate();
            }
        }

        try (PreparedStatement ps = con.prepareStatement(
                "INSERT INTO private_conversation_pair "
                        + "(user1_id, user2_id, conversation_id) VALUES (?, ?, ?)")) {
            ps.setInt(1, Math.min(userA, userB));
            ps.setInt(2, Math.max(userA, userB));
            ps.setInt(3, conversationId);
            ps.executeUpdate();
        }
        return conversationId;
    }

    private static ChatMessageInfo readChatMessage(ResultSet rs, boolean duplicate)
            throws SQLException {
        String content = rs.getString("contenu");
        String delivery = rs.getString("delivery_status");
        MessageDeliveryStatus status;
        try {
            status = MessageDeliveryStatus.valueOf(delivery);
        } catch (RuntimeException e) {
            status = MessageDeliveryStatus.UNKNOWN;
        }
        return new ChatMessageInfo(
                rs.getInt("id"),
                rs.getInt("conversation_id"),
                rs.getInt("expediteur_id"),
                rs.getInt("destinataire_id"),
                rs.getString("expediteur_nom"),
                content == null ? "Message vocal" : content,
                LocalDateTime.parse(rs.getString("dateEnvoi")),
                rs.getInt("lu") != 0,
                status,
                duplicate);
    }

    private static boolean isRetryable(SQLException e) {
        return e.getErrorCode() == 5 || e.getErrorCode() == 6 || e.getErrorCode() == 19;
    }

    private static void rollback(Connection con, SQLException failure) {
        try {
            con.rollback();
        } catch (SQLException rollbackFailure) {
            failure.addSuppressed(rollbackFailure);
        }
    }

    @Override
    public boolean ajouter(Message m, int conversationId) {

        String sql = "INSERT INTO message (conversation_id, expediteur_id, type, contenu, cheminAudio, duree, dateEnvoi) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?)";

        if (m.getDateEnvoi() == null) {
            m.envoyer();
        }

        String type = "NORMAL";
        String cheminAudio = null;
        int duree = 0;

        if (m instanceof MessageVocal) {
            MessageVocal v = (MessageVocal) m;
            type = "VOCAL";
            cheminAudio = v.getCheminAudio();
            duree = v.getDuree();
        }

        try (Connection con = DatabaseConnection.seConnecter()) {

            if (con == null) {
                System.out.println("Impossible de se connecter à SQLite.");
                return false;
            }

            try (PreparedStatement ps = con.prepareStatement(
                    sql, Statement.RETURN_GENERATED_KEYS)) {

                ps.setInt(1, conversationId);
                ps.setInt(2, m.getExpediteur().getId());
                ps.setString(3, type);
                ps.setString(4, m.getContenu());
                ps.setString(5, cheminAudio);
                ps.setInt(6, duree);
                ps.setString(7, m.getDateEnvoi().toString());

                ps.executeUpdate();

                try (ResultSet rs = ps.getGeneratedKeys()) {
                    if (rs.next()) {
                        m.setId(rs.getInt(1));
                        return true;
                    }

                    return false;
                }
            }

        } catch (Exception e) {
            e.printStackTrace();
        }
        return false;
    }

    @Override
    public Message rechercher(int id) {

        String sql = SELECT_MESSAGE + "WHERE m.id = ?";
        Message m = null;

        try (Connection con = DatabaseConnection.seConnecter()) {

            if (con == null)
                return null;

            try (PreparedStatement ps = con.prepareStatement(sql)) {

                ps.setInt(1, id);

                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        m = creerMessage(rs);
                    }
                }
            }

        } catch (Exception e) {
            e.printStackTrace();
        }

        return m;
    }

    @Override
    public List<Message> afficherParConversation(int conversationId) {

        String sql = SELECT_MESSAGE
                + "WHERE m.conversation_id = ? ORDER BY m.dateEnvoi, m.id";

        List<Message> result = new ArrayList<>();

        try (Connection con = DatabaseConnection.seConnecter()) {

            if (con == null)
                return result;

            try (PreparedStatement ps = con.prepareStatement(sql)) {

                ps.setInt(1, conversationId);

                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        result.add(creerMessage(rs));
                    }
                }
            }

        } catch (Exception e) {
            e.printStackTrace();
        }

        return result;
    }

    @Override
    public List<Message> afficherMessagesNonLus(int utilisateurId) {

        String sql = SELECT_MESSAGE
                + "JOIN participant p ON p.conversation_id = m.conversation_id "
                + "WHERE p.utilisateur_id = ? "
                + "AND m.expediteur_id <> ? "
                + "AND m.lu = 0 "
                + "ORDER BY m.dateEnvoi, m.id";

        List<Message> result = new ArrayList<>();

        try (Connection con = DatabaseConnection.seConnecter()) {

            if (con == null)
                return result;

            try (PreparedStatement ps = con.prepareStatement(sql)) {

                ps.setInt(1, utilisateurId);
                ps.setInt(2, utilisateurId);

                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        result.add(creerMessage(rs));
                    }
                }
            }

        } catch (Exception e) {
            e.printStackTrace();
        }

        return result;
    }

    @Override
    public void marquerCommeLus(int conversationId, int utilisateurId) {

        String sql = "UPDATE message SET lu = 1 "
                + "WHERE conversation_id = ? "
                + "AND expediteur_id <> ? "
                + "AND lu = 0";

        try (Connection con = DatabaseConnection.seConnecter()) {

            if (con == null)
                return;

            try (PreparedStatement ps = con.prepareStatement(sql)) {

                ps.setInt(1, conversationId);
                ps.setInt(2, utilisateurId);

                int lignes = ps.executeUpdate();

                System.out.println(lignes + " message(s) marqué(s) comme lu(s).");
            }

        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    @Override
    public void supprimer(int id) {

        String sqlFichiers = "DELETE FROM fichier WHERE message_id = ?";
        String sql = "DELETE FROM message WHERE id = ?";

        try (Connection con = DatabaseConnection.seConnecter()) {

            if (con == null)
                return;

            // Supprimer d'abord les fichiers associés.
            try (PreparedStatement ps1 = con.prepareStatement(sqlFichiers)) {

                ps1.setInt(1, id);
                ps1.executeUpdate();
            }

            // Puis supprimer le message.
            try (PreparedStatement ps2 = con.prepareStatement(sql)) {

                ps2.setInt(1, id);
                ps2.executeUpdate();
            }

        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    // Transforme une ligne SQL en MessageNormal ou MessageVocal.
    private Message creerMessage(ResultSet rs) throws Exception {

        Utilisateur expediteur = new Utilisateur(
                rs.getInt("expediteur_id"),
                rs.getString("nom"),
                "",
                "",
                StatutUtilisateur.valueOf(rs.getString("statut")));

        int id = rs.getInt("id");
        String contenu = rs.getString("contenu");
        LocalDateTime dateEnvoi = LocalDateTime.parse(rs.getString("dateEnvoi"));

        if (rs.getString("type").equals("VOCAL")) {

            return new MessageVocal(
                    id,
                    contenu,
                    dateEnvoi,
                    expediteur,
                    rs.getString("cheminAudio"),
                    rs.getInt("duree"));
        }

        return new MessageNormal(
                id,
                contenu,
                dateEnvoi,
                expediteur);
    }
}
