package com.whatsapp.model;

public class Utilisateur {
    protected int id;
    protected String nom;
    protected String email;
    protected String telephone;
    protected String photoProfil;
    protected String motdepasse;
    protected StatutUtilisateur statut;

    public Utilisateur(int id, String nom, String email, String motdepasse, StatutUtilisateur statut) {
        this(id, nom, email, null, null, motdepasse, statut);
    }

    public Utilisateur(
            int id,
            String nom,
            String email,
            String telephone,
            String motdepasse,
            StatutUtilisateur statut) {
        this(id, nom, email, telephone, null, motdepasse, statut);
    }

    public Utilisateur(
            int id,
            String nom,
            String email,
            String telephone,
            String photoProfil,
            String motdepasse,
            StatutUtilisateur statut) {
        this.id = id;
        this.nom = nom;
        this.email = email;
        this.telephone = telephone;
        this.photoProfil = photoProfil;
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
    public String getTelephone() { return telephone; }
    public String getPhotoProfil() { return photoProfil; }
    public String getMotdepasse() { return motdepasse; }
    public StatutUtilisateur getStatut() { return statut; }

    public void setId(int id) { this.id = id; }
    public void setNom(String nom) { this.nom = nom; }
    public void setEmail(String email) { this.email = email; }
    public void setTelephone(String telephone) { this.telephone = telephone; }
    public void setPhotoProfil(String photoProfil) { this.photoProfil = photoProfil; }
    public void setMotdepasse(String motdepasse) { this.motdepasse = motdepasse; }
    public void setStatut(StatutUtilisateur statut) { this.statut = statut; }
}
