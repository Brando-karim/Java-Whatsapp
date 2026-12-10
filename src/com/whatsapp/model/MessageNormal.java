package com.whatsapp.model;

import java.time.LocalDateTime;

public class MessageNormal extends Message {

    public MessageNormal(int id, String contenu, LocalDateTime dateEnvoi, Utilisateur expediteur) {
        super(id, contenu, dateEnvoi, expediteur);
    }
}
