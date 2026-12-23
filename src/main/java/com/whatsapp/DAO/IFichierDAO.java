package com.whatsapp.DAO;

import com.whatsapp.model.Fichier;

import java.sql.SQLException;
import java.util.List;

public interface IFichierDAO {
    void ajouter(Fichier f, int messageId) throws SQLException;
    Fichier rechercher(int id) throws SQLException;
    List<Fichier> afficherParMessage(int messageId) throws SQLException;
    List<Fichier> afficherParExpediteur(int senderId) throws SQLException;
    void supprimer(int id) throws SQLException;
}
