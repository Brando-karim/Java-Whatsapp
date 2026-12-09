package com.whatsapp.model;

import java.time.LocalDateTime;

public class Message {
    protected int id;
    protected String contenu;
    protected LocalDateTime dateEnvoi;
    protected Utilisateur expediteur;

    public Message(int id, String contenu, LocalDateTime dateEnvoi, Utilisateur expediteur) {
        this.id = id;
        this.contenu = contenu;
        this.dateEnvoi = dateEnvoi;
        this.expediteur = expediteur;
    }

    public void envoyer() {
        dateEnvoi = LocalDateTime.now();
    }

    public int getId() { return id; }
    public String getContenu() { return contenu; }
    public LocalDateTime getDateEnvoi() { return dateEnvoi; }
    public Utilisateur getExpediteur() { return expediteur; }

    public void setId(int id) { this.id = id; }
}
