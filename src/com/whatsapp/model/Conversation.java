package com.whatsapp.model;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

public class Conversation {
    protected int id;
    protected LocalDateTime dateCreation;
    protected List<Message> messages;

    public Conversation(int id, LocalDateTime dateCreation) {
        this.id = id;
        this.dateCreation = dateCreation;
        this.messages = new ArrayList<>();
    }

    public void ajouterMessage(Message m) {
        messages.add(m);
    }

    public List<Message> afficherHistorique() {
        return messages;
    }

    public int getId() { return id; }
    public LocalDateTime getDateCreation() { return dateCreation; }
    public List<Message> getMessages() { return messages; }

    public void setId(int id) { this.id = id; }
}
