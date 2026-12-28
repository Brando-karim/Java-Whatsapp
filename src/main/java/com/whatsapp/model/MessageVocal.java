package com.whatsapp.model;

import java.time.LocalDateTime;

public class MessageVocal extends Message {
    protected String cheminAudio;
    protected int duree; // en secondes

    public MessageVocal(int id, String contenu, LocalDateTime dateEnvoi, Utilisateur expediteur,
                        String cheminAudio, int duree) {
        super(id, contenu, dateEnvoi, expediteur);
        this.cheminAudio = cheminAudio;
        this.duree = duree;
    }

    public String getCheminAudio() { return cheminAudio; }
    public int getDuree() { return duree; }
}
