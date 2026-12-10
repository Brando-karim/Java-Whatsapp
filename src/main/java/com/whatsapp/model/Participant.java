package com.whatsapp.model;

import java.time.LocalDateTime;

public class Participant {
    protected Utilisateur utilisateur;
    protected LocalDateTime dateAdhesion;
    protected String role; // "admin" ou "membre"

    public Participant(Utilisateur utilisateur, LocalDateTime dateAdhesion, String role) {
        this.utilisateur = utilisateur;
        this.dateAdhesion = dateAdhesion;
        this.role = role;
    }

    public Utilisateur getUtilisateur() { return utilisateur; }
    public LocalDateTime getDateAdhesion() { return dateAdhesion; }
    public String getRole() { return role; }

    public void setRole(String role) { this.role = role; }
}
