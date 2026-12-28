package com.whatsapp.call;

import java.time.LocalDateTime;
import java.util.UUID;

/** Modele d'un appel 1-a-1 (equivalent de la classe Appel du diagramme). */
public class Call {
    private final String id;
    private final String caller;
    private final String callee;
    private final CallType type;
    private volatile CallStatus status;
    private volatile LocalDateTime dateDebut;
    private volatile LocalDateTime dateFin;

    public Call(String caller, String callee, CallType type) {
        this.id = UUID.randomUUID().toString();
        this.caller = caller;
        this.callee = callee;
        this.type = type;
        this.status = CallStatus.EN_ATTENTE;
    }

    public void start() {
        this.status = CallStatus.EN_COURS;
        this.dateDebut = LocalDateTime.now();
    }

    public void refuse() {
        this.status = CallStatus.REFUSE;
        this.dateFin = LocalDateTime.now();
    }

    public void cancel() {
        this.status = CallStatus.ANNULE;
        this.dateFin = LocalDateTime.now();
    }

    public void expire() {
        this.status = CallStatus.EXPIRE;
        this.dateFin = LocalDateTime.now();
    }

    public void end() {
        this.status = CallStatus.TERMINE;
        this.dateFin = LocalDateTime.now();
    }

    /** Retourne l'autre participant de l'appel. */
    public String getOther(String user) {
        return user.equals(caller) ? callee : caller;
    }

    public String getId() { return id; }
    public String getCaller() { return caller; }
    public String getCallee() { return callee; }
    public CallType getType() { return type; }
    public CallStatus getStatus() { return status; }
    public LocalDateTime getDateDebut() { return dateDebut; }
    public LocalDateTime getDateFin() { return dateFin; }

    @Override
    public String toString() {
        return "Call{" + caller + " -> " + callee + ", " + type + ", " + status + "}";
    }
}
