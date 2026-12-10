package com.whatsapp.model;

import java.time.LocalDateTime;

public class ConversationPrivee extends Conversation {
    protected Utilisateur utilisateur1;
    protected Utilisateur utilisateur2;

    public ConversationPrivee(int id, LocalDateTime dateCreation, Utilisateur utilisateur1, Utilisateur utilisateur2) {
        super(id, dateCreation);
        this.utilisateur1 = utilisateur1;
        this.utilisateur2 = utilisateur2;
    }

    public Utilisateur getUtilisateur1() { return utilisateur1; }
    public Utilisateur getUtilisateur2() { return utilisateur2; }
}
