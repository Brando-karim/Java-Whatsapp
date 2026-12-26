package com.whatsapp.meeting;

import com.whatsapp.call.CallType;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Reunion audio/video multi-utilisateurs (equivalent de Reunion). */
public class Meeting {
    private final String id;
    private final CallType type;
    private final String displayName;
    private final LocalDateTime dateDebut = LocalDateTime.now();
    private volatile LocalDateTime dateFin;
    private final Map<String, MeetingParticipant> participants = new LinkedHashMap<>();

    public Meeting(String id, CallType type) {
        this(id, type, id);
    }

    public Meeting(String id, CallType type, String displayName) {
        this.id = id;
        this.type = type;
        this.displayName = displayName == null || displayName.isBlank() ? id : displayName;
    }

    public synchronized void addParticipant(String username) {
        participants.putIfAbsent(username, new MeetingParticipant(username));
    }

    public synchronized void removeParticipant(String username) {
        MeetingParticipant p = participants.remove(username);
        if (p != null) {
            p.leave();
        }
    }

    public synchronized List<String> getParticipantNames() {
        return new ArrayList<>(participants.keySet());
    }

    public synchronized boolean isEmpty() { return participants.isEmpty(); }

    public void close() { this.dateFin = LocalDateTime.now(); }

    public String getId() { return id; }
    public CallType getType() { return type; }
    public String getDisplayName() { return displayName; }
    public LocalDateTime getDateDebut() { return dateDebut; }
    public LocalDateTime getDateFin() { return dateFin; }
}
