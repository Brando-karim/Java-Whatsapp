package com.whatsapp.model;

public class utilisateur {
    protected int id ;
    protected String nom;
    protected String email;
    protected String motdepasse;
    protected StatutUtilisateur statut;

    public utilisateur(int id,String nom,String email,String motdepasse,StatutUtilisateur statut){
        this.id=id;
        this.nom=nom;
        this.email=email;
        this.motdepasse=motdepasse;
        this.statut=statut;


    }
}
