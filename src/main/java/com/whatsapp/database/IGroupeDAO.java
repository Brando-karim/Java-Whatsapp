package com.whatsapp.database;

import com.whatsapp.model.Groupe;

import java.util.List;

public interface IGroupeDAO {
    void ajouter(Groupe g);
    Groupe rechercher(int id);
    List<Groupe> afficher();
    void modifier(Groupe g);
    void supprimer(int id);
}
