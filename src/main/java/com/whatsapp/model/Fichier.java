package com.whatsapp.model;

public class Fichier {
    protected int id;
    protected int messageId;
    protected int senderId;
    protected String nom;
    protected String chemin;
    protected String format;
    protected double taille;
    protected String mimeType;
    protected String storageReference;
    protected String attachmentType;

    public Fichier(int id, String nom, String chemin, String format, double taille) {
        this(id, 0, 0, nom, chemin, format, taille, null, null, null);
    }

    public Fichier(
            int id,
            int messageId,
            int senderId,
            String nom,
            String chemin,
            String format,
            double taille,
            String mimeType,
            String storageReference,
            String attachmentType) {
        this.id = id;
        this.messageId = messageId;
        this.senderId = senderId;
        this.nom = nom;
        this.chemin = chemin;
        this.format = format;
        this.taille = taille;
        this.mimeType = mimeType;
        this.storageReference = storageReference;
        this.attachmentType = attachmentType;
    }

    public int getId() { return id; }
    public int getMessageId() { return messageId; }
    public int getSenderId() { return senderId; }
    public String getNom() { return nom; }
    public String getChemin() { return chemin; }
    public String getFormat() { return format; }
    public double getTaille() { return taille; }
    public String getMimeType() { return mimeType; }
    public String getStorageReference() { return storageReference; }
    public String getAttachmentType() { return attachmentType; }

    public void setId(int id) { this.id = id; }
    public void setMessageId(int messageId) { this.messageId = messageId; }
    public void setSenderId(int senderId) { this.senderId = senderId; }
}
