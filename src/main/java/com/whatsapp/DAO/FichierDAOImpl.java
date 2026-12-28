package com.whatsapp.DAO;

import com.whatsapp.model.Fichier;
import com.whatsapp.protocol.Attachment;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

public class FichierDAOImpl implements IFichierDAO {

    // Use the caller's transaction so a failed upload never leaves an empty bubble.
    static void store(Connection db, int messageId, int sender, String text, byte[] bytes)
            throws SQLException {
        Attachment file = Attachment.parse(text);
        if (file == null || bytes.length != file.size()) throw new SQLException("Invalid file");
        try (var insert = db.prepareStatement("""
                INSERT INTO fichier(message_id,sender_id,nom,chemin,taille,storage_reference,
                                    type_piece_jointe,payload)
                VALUES(?,?,?,'',?,?,?,?)
                """)) {
            insert.setInt(1, messageId);
            insert.setInt(2, sender);
            insert.setString(3, file.name());
            insert.setInt(4, file.size());
            insert.setString(5, "sqlite:" + messageId);
            insert.setString(6, file.preview().isEmpty() ? "OTHER" : "IMAGE");
            insert.setBytes(7, bytes);
            insert.executeUpdate();
        }
    }

    public byte[] download(int messageId, int viewer) throws SQLException {
        try (var db = DatabaseConnection.seConnecter()) {
            if (db == null) throw new SQLException("Database unavailable");
            try (var query = db.prepareStatement("""
                    SELECT f.payload FROM fichier f JOIN message m ON m.id=f.message_id
                    JOIN participant p ON p.conversation_id=m.conversation_id
                    WHERE f.message_id=? AND p.utilisateur_id=? AND f.payload IS NOT NULL
                    AND length(f.payload) <= ?
                    """)) {
                query.setInt(1, messageId);
                query.setInt(2, viewer);
                query.setInt(3, Attachment.MAX_BYTES);
                try (var result = query.executeQuery()) {
                    if (!result.next()) throw new SQLException("File unavailable");
                    return result.getBytes(1);
                }
            }
        }
    }

    private static final String SELECT_ATTACHMENT =
            "SELECT id, message_id, sender_id, nom, chemin, format, taille, "
                    + "mime_type, storage_reference, type_piece_jointe FROM fichier ";

    @Override
    public void ajouter(Fichier f, int messageId) throws SQLException {
        if (f == null || messageId <= 0) {
            throw new SQLException("Invalid attachment or message.");
        }
        try (Connection con = DatabaseConnection.seConnecter()) {
            if (con == null) {
                throw new SQLException("Unable to connect to the attachment database.");
            }
            int senderId;
            try (PreparedStatement findSender = con.prepareStatement(
                    "SELECT expediteur_id FROM message WHERE id = ?")) {
                findSender.setInt(1, messageId);
                try (ResultSet rs = findSender.executeQuery()) {
                    if (!rs.next()) {
                        throw new SQLException("Attachment message does not exist.");
                    }
                    senderId = rs.getInt("expediteur_id");
                }
            }
            if (f.getSenderId() > 0 && f.getSenderId() != senderId) {
                throw new SQLException("Attachment sender does not match message.");
            }

            String sql = "INSERT INTO fichier "
                    + "(message_id, sender_id, nom, chemin, format, taille, "
                    + "mime_type, storage_reference, type_piece_jointe) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)";
            try (PreparedStatement ps = con.prepareStatement(
                    sql, Statement.RETURN_GENERATED_KEYS)) {
                ps.setInt(1, messageId);
                ps.setInt(2, senderId);
                ps.setString(3, f.getNom());
                ps.setString(4, f.getChemin());
                ps.setString(5, f.getFormat());
                ps.setDouble(6, f.getTaille());
                ps.setString(7, resolveMimeType(f.getMimeType(), f.getFormat()));
                ps.setString(8, resolveStorageReference(
                        f.getStorageReference(), f.getChemin()));
                ps.setString(9, resolveAttachmentType(
                        f.getAttachmentType(), f.getMimeType(), f.getFormat()));
                if (ps.executeUpdate() != 1) {
                    throw new SQLException("Could not persist attachment.");
                }
                try (ResultSet rs = ps.getGeneratedKeys()) {
                    if (!rs.next()) {
                        throw new SQLException("SQLite did not return an attachment ID.");
                    }
                    f.setId(rs.getInt(1));
                    f.setMessageId(messageId);
                    f.setSenderId(senderId);
                }
            }
        }
    }

    @Override
    public Fichier rechercher(int id) throws SQLException {
        try (Connection con = DatabaseConnection.seConnecter()) {
            if (con == null) {
                throw new SQLException("Unable to connect to the attachment database.");
            }
            try (PreparedStatement ps = con.prepareStatement(
                    SELECT_ATTACHMENT + "WHERE id = ?")) {
                ps.setInt(1, id);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        return creerFichier(rs);
                    }
                }
            }
        }
        return null;
    }

    @Override
    public List<Fichier> afficherParMessage(int messageId) throws SQLException {
        List<Fichier> result = new ArrayList<>();
        try (Connection con = DatabaseConnection.seConnecter()) {
            if (con == null) {
                throw new SQLException("Unable to connect to the attachment database.");
            }
            try (PreparedStatement ps = con.prepareStatement(
                    SELECT_ATTACHMENT + "WHERE message_id = ? ORDER BY id")) {
                ps.setInt(1, messageId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        result.add(creerFichier(rs));
                    }
                }
            }
        }
        return result;
    }

    @Override
    public List<Fichier> afficherParExpediteur(int senderId) throws SQLException {
        List<Fichier> result = new ArrayList<>();
        try (Connection con = DatabaseConnection.seConnecter()) {
            if (con == null) {
                throw new SQLException("Unable to connect to the attachment database.");
            }
            try (PreparedStatement ps = con.prepareStatement(
                    SELECT_ATTACHMENT + "WHERE sender_id = ? ORDER BY id")) {
                ps.setInt(1, senderId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        result.add(creerFichier(rs));
                    }
                }
            }
        }
        return result;
    }

    @Override
    public void supprimer(int id) throws SQLException {
        try (Connection con = DatabaseConnection.seConnecter()) {
            if (con == null) {
                throw new SQLException("Unable to connect to the attachment database.");
            }
            try (PreparedStatement ps = con.prepareStatement(
                    "DELETE FROM fichier WHERE id = ?")) {
                ps.setInt(1, id);
                ps.executeUpdate();
            }
        }
    }

    private static Fichier creerFichier(ResultSet rs) throws SQLException {
        return new Fichier(
                rs.getInt("id"),
                rs.getInt("message_id"),
                rs.getInt("sender_id"),
                rs.getString("nom"),
                rs.getString("chemin"),
                rs.getString("format"),
                rs.getDouble("taille"),
                rs.getString("mime_type"),
                rs.getString("storage_reference"),
                rs.getString("type_piece_jointe"));
    }

    private static String resolveMimeType(String mimeType, String format) {
        if (mimeType != null && !mimeType.isBlank()) {
            return mimeType.trim();
        }
        if (format == null || format.isBlank()) {
            return "application/octet-stream";
        }
        String normalized = format.trim().toLowerCase();
        if (normalized.contains("/")) {
            return normalized;
        }
        return switch (normalized) {
            case "jpg", "jpeg" -> "image/jpeg";
            case "png" -> "image/png";
            case "gif" -> "image/gif";
            case "webp" -> "image/webp";
            case "svg" -> "image/svg+xml";
            case "pdf" -> "application/pdf";
            case "txt" -> "text/plain";
            case "doc" -> "application/msword";
            case "docx" ->
                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
            case "zip" -> "application/zip";
            default -> "application/octet-stream";
        };
    }

    private static String resolveStorageReference(String reference, String path) {
        if (reference != null && !reference.isBlank()) {
            return reference.trim();
        }
        return path;
    }

    private static String resolveAttachmentType(
            String attachmentType,
            String mimeType,
            String format) {
        if (attachmentType != null && !attachmentType.isBlank()) {
            return attachmentType.trim().toUpperCase();
        }
        String resolvedMime = resolveMimeType(mimeType, format).toLowerCase();
        if (resolvedMime.startsWith("image/")) {
            return "IMAGE";
        }
        if (resolvedMime.startsWith("text/")
                || resolvedMime.startsWith("application/")) {
            return "DOCUMENT";
        }
        return "OTHER";
    }
}
