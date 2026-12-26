package com.whatsapp.DAO;

import com.whatsapp.model.Groupe;
import com.whatsapp.model.GroupInfo;

import java.sql.SQLException;
import java.util.List;
import java.util.Set;

public interface IGroupeDAO {
    void ajouter(Groupe g);
    Groupe rechercher(int id);
    List<Groupe> afficher();
    void modifier(Groupe g);
    void supprimer(int id);
    GroupInfo creerGroupe(int creatorId, String name, Set<Integer> memberIds)
            throws SQLException;
    GroupInfo rechercherInfos(int groupId) throws SQLException;
    List<GroupInfo> afficherPourUtilisateur(int userId) throws SQLException;
}
