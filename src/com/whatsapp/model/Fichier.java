package com.whatsapp.model;

public class Fichier {
    protected int id;
    protected String nom;
    protected String chemin;
    protected String format;
    protected double taille;

    public Fichier(int id, String nom, String chemin, String format, double taille) {
        this.id = id;
        this.nom = nom;
        this.chemin = chemin;
        this.format = format;
        this.taille = taille;
    }

    public int getId() { return id; }
    public String getNom() { return nom; }
    public String getChemin() { return chemin; }
    public String getFormat() { return format; }
    public double getTaille() { return taille; }

    public void setId(int id) { this.id = id; }
}
