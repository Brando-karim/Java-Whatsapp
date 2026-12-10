package com.whatsapp.meeting;

import java.time.LocalDateTime;

/** Participant a une reunion (equivalent de ReunionParticipant). */
public class MeetingParticipant {
    private final String username;
    private final LocalDateTime dateArrivee;
    private volatile LocalDateTime dateDepart;

    public MeetingParticipant(String username) {
        this.username = username;
        this.dateArrivee = LocalDateTime.now();
    }

    public void leave() { this.dateDepart = LocalDateTime.now(); }

    public String getUsername() { return username; }
    public LocalDateTime getDateArrivee() { return dateArrivee; }
    public LocalDateTime getDateDepart() { return dateDepart; }
}
