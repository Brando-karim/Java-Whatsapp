package com.whatsapp.model;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

public class Groupe extends Conversation {
    protected String nom;
    protected String description;
    protected List<Participant> membres;

    public Groupe(int id, LocalDateTime dateCreation, String nom, String description) {
        super(id, dateCreation);
        this.nom = nom;
        this.description = description;
        this.membres = new ArrayList<>();
    }

    public void ajouterMembre(Utilisateur u) {
        membres.add(new Participant(u, LocalDateTime.now(), "membre"));
    }

    public void retirerMembre(Utilisateur u) {
        for (int i = 0; i < membres.size(); i++) {
            if (membres.get(i).getUtilisateur().getId() == u.getId()) {
                membres.remove(i);
                return;
            }
        }
    }

    public String getNom() { return nom; }
    public String getDescription() { return description; }
    public List<Participant> getMembres() { return membres; }

    public void setNom(String nom) { this.nom = nom; }
    public void setDescription(String description) { this.description = description; }
}
