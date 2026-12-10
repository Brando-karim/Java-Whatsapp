package com.whatsapp.database;

import com.whatsapp.model.Fichier;

import java.util.List;

public interface IFichierDAO {
    void ajouter(Fichier f, int messageId);
    Fichier rechercher(int id);
    List<Fichier> afficherParMessage(int messageId);
    void supprimer(int id);
}
