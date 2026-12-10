package com.whatsapp.call;

/**
 * Messages de signalisation (texte, champs separes par '|').
 * Exemple : CALL_REQUEST|alice|VIDEO
 */
public final class CallSignal {

    private CallSignal() { }

    // Client -> Serveur
    public static final String REGISTER = "REGISTER";
    public static final String CALL_REQUEST = "CALL_REQUEST";
    public static final String CALL_ACCEPT = "CALL_ACCEPT";
    public static final String CALL_REJECT = "CALL_REJECT";
    public static final String CALL_END = "CALL_END";
    public static final String MEETING_JOIN = "MEETING_JOIN";
    public static final String MEETING_LEAVE = "MEETING_LEAVE";

    // Serveur -> Client
    public static final String REGISTERED = "REGISTERED";
    public static final String INCOMING_CALL = "INCOMING_CALL";
    public static final String CALL_ACCEPTED = "CALL_ACCEPTED";
    public static final String CALL_REJECTED = "CALL_REJECTED";
    public static final String CALL_ENDED = "CALL_ENDED";
    public static final String CALL_FAILED = "CALL_FAILED";
    public static final String MEETING_JOINED = "MEETING_JOINED";
    public static final String PARTICIPANT_JOINED = "PARTICIPANT_JOINED";
    public static final String PARTICIPANT_LEFT = "PARTICIPANT_LEFT";
    public static final String ERROR = "ERROR";

    public static String build(String command, String... args) {
        StringBuilder sb = new StringBuilder(command);
        for (String a : args) {
            sb.append('|').append(a);
        }
        return sb.toString();
    }

    public static String[] parse(String text) {
        return text.split("\\|", -1);
    }
}
