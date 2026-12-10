package com.whatsapp.model;

public class Utilisateur {
    protected int id;
    protected String nom;
    protected String email;
    protected String motdepasse;
    protected StatutUtilisateur statut;

    public Utilisateur(int id, String nom, String email, String motdepasse, StatutUtilisateur statut) {
        this.id = id;
        this.nom = nom;
        this.email = email;
        this.motdepasse = motdepasse;
        this.statut = statut;
    }

    public boolean seConnecter() {
        statut = StatutUtilisateur.CONNECTE;
        return true;
    }

    public void seDeconnecter() {
        statut = StatutUtilisateur.DECONNECTE;
    }

    public int getId() { return id; }
    public String getNom() { return nom; }
    public String getEmail() { return email; }
    public String getMotdepasse() { return motdepasse; }
    public StatutUtilisateur getStatut() { return statut; }

    public void setId(int id) { this.id = id; }
    public void setNom(String nom) { this.nom = nom; }
    public void setEmail(String email) { this.email = email; }
    public void setMotdepasse(String motdepasse) { this.motdepasse = motdepasse; }
    public void setStatut(StatutUtilisateur statut) { this.statut = statut; }
}
