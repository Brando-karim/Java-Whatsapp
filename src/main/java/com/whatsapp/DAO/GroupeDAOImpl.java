
package com.whatsapp.DAO;

import com.whatsapp.model.Groupe;
import com.whatsapp.protocol.DataProtocol.GroupMessage;
import java.sql.SQLException;
import com.whatsapp.model.ContactInfo;
import com.whatsapp.model.GroupInfo;
import com.whatsapp.model.Participant;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public class GroupeDAOImpl implements IGroupeDAO {

    @Override
    public void ajouter(Groupe g) {
        String sql = "INSERT INTO conversation "
                + "(type, dateCreation, nom, description) "
                + "VALUES ('GROUPE', ?, ?, ?)";

        String sqlParticipant = "INSERT INTO participant "
                + "(conversation_id, utilisateur_id, dateAdhesion, role) "
                + "VALUES (?, ?, ?, ?)";

        try (Connection con = DatabaseConnection.seConnecter()) {
            if (con == null) {
                System.out.println("Connexion à la base impossible.");
                return;
            }

            con.setAutoCommit(false);

            try {
                // Création du groupe
                try (PreparedStatement ps = con.prepareStatement(
                        sql, Statement.RETURN_GENERATED_KEYS)) {

                    ps.setString(1, g.getDateCreation().toString());
                    ps.setString(2, g.getNom());
                    ps.setString(3, g.getDescription());
                    ps.executeUpdate();

                    try (ResultSet rs = ps.getGeneratedKeys()) {
                        if (rs.next()) {
                            g.setId(rs.getInt(1));
                        } else {
                            throw new Exception(
                                    "Impossible de récupérer l'identifiant du groupe."
                            );
                        }
                    }
                }

                // Ajout des membres
                try (PreparedStatement ps = con.prepareStatement(sqlParticipant)) {
                    for (Participant p : g.getMembres()) {
                        ps.setInt(1, g.getId());
                        ps.setInt(2, p.getUtilisateur().getId());
                        ps.setString(3, p.getDateAdhesion().toString());
                        ps.setString(4, p.getRole());
                        ps.executeUpdate();
                    }
                }

                con.commit();

            } catch (Exception e) {
                con.rollback();
                throw e;
            }

        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    @Override
    public Groupe rechercher(int id) {
        String sql = "SELECT dateCreation, nom, description "
                + "FROM conversation WHERE id = ? AND type = 'GROUPE'";

        Groupe g = null;

        try (Connection con = DatabaseConnection.seConnecter()) {
            if (con == null) {
                System.out.println("Connexion à la base impossible.");
                return null;
            }

            try (PreparedStatement ps = con.prepareStatement(sql)) {
                ps.setInt(1, id);

                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        LocalDateTime date = LocalDateTime.parse(
                                rs.getString("dateCreation")
                        );

                        g = new Groupe(
                                id,
                                date,
                                rs.getString("nom"),
                                rs.getString("description")
                        );
                    }
                }
            }

        } catch (Exception e) {
            e.printStackTrace();
        }

        // Charger les membres après la fermeture de la connexion.
        if (g != null) {
            g.getMembres().addAll(
                    new ParticipantDAOImpl().afficherParGroupe(id)
            );
        }

        return g;
    }

    @Override
    public List<Groupe> afficher() {
        String sql = "SELECT id FROM conversation WHERE type = 'GROUPE'";

        List<Integer> ids = new ArrayList<>();

        try (Connection con = DatabaseConnection.seConnecter()) {
            if (con == null) {
                System.out.println("Connexion à la base impossible.");
                return new ArrayList<>();
            }

            try (PreparedStatement ps = con.prepareStatement(sql);
                 ResultSet rs = ps.executeQuery()) {

                while (rs.next()) {
                    ids.add(rs.getInt("id"));
                }
            }

        } catch (Exception e) {
            e.printStackTrace();
        }

        List<Groupe> result = new ArrayList<>();

        for (int id : ids) {
            Groupe g = rechercher(id);
            if (g != null) {
                result.add(g);
            }
        }

        return result;
    }

    @Override
    public void modifier(Groupe g) {
        String sql = "UPDATE conversation "
                + "SET nom = ?, description = ? WHERE id = ?";

        try (Connection con = DatabaseConnection.seConnecter()) {
            if (con == null) {
                System.out.println("Connexion à la base impossible.");
                return;
            }

            try (PreparedStatement ps = con.prepareStatement(sql)) {
                ps.setString(1, g.getNom());
                ps.setString(2, g.getDescription());
                ps.setInt(3, g.getId());
                ps.executeUpdate();
            }

        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    @Override
    public void supprimer(int id) {
        new ConversationDAOImpl().supprimer(id);
    }

    @Override
    public GroupInfo creerGroupe(int creatorId, String name, Set<Integer> memberIds)
            throws java.sql.SQLException {
        if (creatorId <= 0 || name == null || name.isBlank() || name.trim().length() > 100
                || memberIds == null || memberIds.isEmpty() || memberIds.size() > 256
                || memberIds.contains(creatorId)
                || memberIds.stream().anyMatch(id -> id == null || id <= 0)) {
            throw new java.sql.SQLException("Invalid group creation request.");
        }

        try (Connection con = DatabaseConnection.forWriteTransaction()) {
            if (con == null) {
                throw new java.sql.SQLException("Unable to connect to the group database.");
            }
            con.setAutoCommit(false);
            try {
                validateUsersExist(con, creatorId, memberIds);

                LocalDateTime createdAt = LocalDateTime.now();
                int groupId;
                try (PreparedStatement ps = con.prepareStatement(
                        "INSERT INTO conversation (type, dateCreation, nom, description) "
                                + "VALUES ('GROUPE', ?, ?, '')",
                        Statement.RETURN_GENERATED_KEYS)) {
                    ps.setString(1, createdAt.toString());
                    ps.setString(2, name.trim());
                    ps.executeUpdate();
                    try (ResultSet keys = ps.getGeneratedKeys()) {
                        if (!keys.next()) {
                            throw new java.sql.SQLException(
                                    "SQLite did not return a group ID.");
                        }
                        groupId = keys.getInt(1);
                    }
                }

                String participantSql = "INSERT INTO participant "
                        + "(conversation_id, utilisateur_id, dateAdhesion, role) "
                        + "VALUES (?, ?, ?, ?)";
                try (PreparedStatement ps = con.prepareStatement(participantSql)) {
                    addGroupMember(ps, groupId, creatorId, createdAt, "admin");
                    for (int memberId : new LinkedHashSet<>(memberIds)) {
                        addGroupMember(ps, groupId, memberId, createdAt, "membre");
                    }
                }

                GroupInfo group = readGroupInfo(con, groupId);
                con.commit();
                return group;
            } catch (java.sql.SQLException e) {
                con.rollback();
                throw e;
            }
        }
    }

    public GroupMessage send(int groupId, int userId, String name, String text) throws SQLException {
        return send(groupId, userId, name, text, null);
    }

    public GroupMessage send(int groupId, int userId, String name, String text, byte[] file) throws SQLException {
        String now = LocalDateTime.now().toString();
        try (Connection db = DatabaseConnection.seConnecter()) {
            if (db == null) throw new SQLException("Group database unavailable");
            db.setAutoCommit(false);
            try (var insert = db.prepareStatement("""
                    INSERT INTO message(conversation_id, expediteur_id, type, contenu, dateEnvoi)
                    SELECT c.id, p.utilisateur_id, 'NORMAL', ?, ?
                    FROM conversation c JOIN participant p ON c.id=p.conversation_id
                    WHERE c.type='GROUPE' AND c.id=? AND p.utilisateur_id=?
                    """, Statement.RETURN_GENERATED_KEYS)) {
                insert.setString(1, text);
                insert.setString(2, now);
                insert.setInt(3, groupId);
                insert.setInt(4, userId);
                if (insert.executeUpdate() != 1) throw new SQLException("Not a group member");
                try (var keys = insert.getGeneratedKeys()) {
                    if (!keys.next()) throw new SQLException("Missing group message ID");
                    int id = keys.getInt(1);
                    if (file != null) FichierDAOImpl.store(db, id, userId, text, file);
                    db.commit();
                    return new GroupMessage(groupId, id, userId, name, text, now);
                }
            } catch (SQLException e) {
                db.rollback();
                throw e;
            }
        }
    }

    public List<GroupMessage> history(int groupId, int userId) throws SQLException {
        List<GroupMessage> messages = new ArrayList<>();
        try (Connection db = DatabaseConnection.seConnecter()) {
            if (db == null) throw new SQLException("Group database unavailable");
            try (var query = db.prepareStatement("""
                    SELECT m.id, u.id, u.nom, m.contenu, m.dateEnvoi
                    FROM message m JOIN utilisateur u ON u.id=m.expediteur_id
                    JOIN conversation c ON c.id=m.conversation_id
                    JOIN participant p ON p.conversation_id=c.id
                    WHERE c.type='GROUPE' AND c.id=? AND p.utilisateur_id=? AND m.type='NORMAL'
                    ORDER BY m.id DESC LIMIT 500
                    """)) {
                query.setInt(1, groupId);
                query.setInt(2, userId);
                try (var rows = query.executeQuery()) {
                    while (rows.next()) {
                        messages.add(new GroupMessage(groupId, rows.getInt(1), rows.getInt(2),
                                rows.getString(3), rows.getString(4), rows.getString(5)));
                    }
                }
            }
        }
        return messages.reversed();
    }

    @Override
    public GroupInfo rechercherInfos(int groupId) throws java.sql.SQLException {
        if (groupId <= 0) {
            throw new java.sql.SQLException("Invalid group ID.");
        }
        try (Connection con = DatabaseConnection.seConnecter()) {
            if (con == null) {
                throw new java.sql.SQLException("Unable to connect to the group database.");
            }
            return readGroupInfo(con, groupId);
        }
    }

    @Override
    public List<GroupInfo> afficherPourUtilisateur(int userId)
            throws java.sql.SQLException {
        if (userId <= 0) {
            throw new java.sql.SQLException("Invalid user ID.");
        }
        try (Connection con = DatabaseConnection.seConnecter()) {
            if (con == null) {
                throw new java.sql.SQLException("Unable to connect to the group database.");
            }
            List<GroupInfo> groups = new ArrayList<>();
            List<Integer> groupIds = new ArrayList<>();
            try (PreparedStatement ps = con.prepareStatement(
                    "SELECT c.id FROM conversation c "
                            + "JOIN participant p ON p.conversation_id = c.id "
                            + "WHERE c.type = 'GROUPE' AND p.utilisateur_id = ? "
                            + "ORDER BY c.id")) {
                ps.setInt(1, userId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        groupIds.add(rs.getInt("id"));
                    }
                }
            }
            for (int groupId : groupIds) {
                GroupInfo group = readGroupInfo(con, groupId);
                if (group != null) {
                    groups.add(group);
                }
            }
            return List.copyOf(groups);
        }
    }

    private static void validateUsersExist(
            Connection con,
            int creatorId,
            Set<Integer> memberIds) throws java.sql.SQLException {
        Set<Integer> expected = new LinkedHashSet<>(memberIds);
        expected.add(creatorId);
        Set<Integer> found = new java.util.HashSet<>();
        try (PreparedStatement ps = con.prepareStatement(
                "SELECT id FROM utilisateur WHERE id = ?")) {
            for (int userId : expected) {
                ps.setInt(1, userId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        found.add(userId);
                    }
                }
            }
        }
        if (!found.equals(expected)) {
            throw new java.sql.SQLException("A group member account does not exist.");
        }
    }

    private static void addGroupMember(
            PreparedStatement ps,
            int groupId,
            int userId,
            LocalDateTime joinedAt,
            String role) throws java.sql.SQLException {
        ps.setInt(1, groupId);
        ps.setInt(2, userId);
        ps.setString(3, joinedAt.toString());
        ps.setString(4, role);
        ps.executeUpdate();
    }

    private static GroupInfo readGroupInfo(Connection con, int groupId)
            throws java.sql.SQLException {
        String name;
        try (PreparedStatement ps = con.prepareStatement(
                "SELECT nom FROM conversation WHERE id = ? AND type = 'GROUPE'")) {
            ps.setInt(1, groupId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                name = rs.getString("nom");
            }
        }

        List<ContactInfo> members = new ArrayList<>();
        try (PreparedStatement ps = con.prepareStatement(
                "SELECT u.id, u.nom FROM participant p "
                        + "JOIN utilisateur u ON u.id = p.utilisateur_id "
                        + "WHERE p.conversation_id = ? ORDER BY p.rowid")) {
            ps.setInt(1, groupId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    members.add(new ContactInfo(
                            rs.getInt("id"), rs.getString("nom"), false));
                }
            }
        }
        if (members.isEmpty()) {
            throw new java.sql.SQLException("Group has no members.");
        }
        return new GroupInfo(groupId, name, members);
    }
}
