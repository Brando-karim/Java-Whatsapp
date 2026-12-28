package com.whatsapp.call;

import com.whatsapp.media.AudioHandler;
import com.whatsapp.media.MediaPacket;
import com.whatsapp.media.ParticipantStreamManager;
import com.whatsapp.media.VideoHandler;
import com.whatsapp.meeting.Meeting;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * Cote CLIENT : connexion au CallServer, gestion des appels et des reunions.
 * Les evenements reseau et les changements locaux sont envoyes au CallListener.
 */
public class CallManager {
    private final String username;
    private final CallListener listener;

    private Socket socket;
    private DataInputStream in;
    private DataOutputStream out;
    private volatile boolean connected;

    private volatile Call currentCall;
    private volatile Call pendingIncoming;
    private volatile String pendingGroupCallRoom;
    private volatile CallType pendingGroupCallType;
    private volatile boolean groupCallStarting;
    private volatile Meeting currentMeeting;

    private AudioHandler audio;
    private VideoHandler video;
    private ParticipantStreamManager streams;
    private boolean mediaActive;
    private volatile boolean micMuted;
    private volatile boolean cameraEnabled = true;

    public CallManager(String username, CallListener listener) {
        this.username = username;
        this.listener = listener;
    }

    // ---------- Connexion ----------

    public void connect(String host, int port) throws IOException {
        connect(host, port, null);
    }

    public void connect(String host, int port, String token) throws IOException {
        socket = new Socket();
        socket.connect(new java.net.InetSocketAddress(host, port), 5000);
        in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
        out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
        connected = true;
        Thread reader = new Thread(this::readLoop, "call-reader");
        reader.setDaemon(true);
        reader.start();
        sendSignal(token == null ? CallSignal.build(CallSignal.REGISTER, username)
                : CallSignal.build(CallSignal.REGISTER, username, token));
    }

    public void disconnect() {
        boolean wasConnected = connected;
        connected = false;
        stopMedia();
        currentCall = null;
        pendingIncoming = null;
        pendingGroupCallRoom = null;
        pendingGroupCallType = null;
        groupCallStarting = false;
        currentMeeting = null;
        try {
            if (socket != null) {
                socket.close();
            }
        } catch (IOException ignored) {
            // rien a faire
        }
        if (wasConnected) {
            listener.onDisconnected();
        }
    }

    // ---------- Appels 1-a-1 ----------

    public void startCall(String target, CallType type) {
        if (currentCall != null || pendingIncoming != null || pendingGroupCallRoom != null
                || groupCallStarting
                || currentMeeting != null) {
            listener.onCallFailed("ALREADY_IN_CALL");
            return;
        }
        currentCall = new Call(username, target, type);
        sendSignal(CallSignal.build(CallSignal.CALL_REQUEST, target, type.name()));
    }

    public void acceptCall() {
        Call incoming = pendingIncoming;
        if (incoming == null) {
            return;
        }
        pendingIncoming = null;
        currentCall = incoming;
        sendSignal(CallSignal.build(CallSignal.CALL_ACCEPT));
    }

    public void rejectCall() {
        if (pendingIncoming == null) {
            return;
        }
        pendingIncoming = null;
        sendSignal(CallSignal.build(CallSignal.CALL_REJECT));
    }

    public void startGroupCall(int groupId, CallType type) {
        if (groupId <= 0) {
            listener.onCallFailed("INVALID_GROUP");
            return;
        }
        if (!connected) {
            listener.onCallFailed("NOT_CONNECTED");
            return;
        }
        if (currentCall != null || pendingIncoming != null || pendingGroupCallRoom != null
                || groupCallStarting || currentMeeting != null) {
            listener.onCallFailed("ALREADY_IN_CALL");
            return;
        }
        groupCallStarting = true;
        sendSignal(CallSignal.build(
                CallSignal.GROUP_CALL_START, String.valueOf(groupId), type.name()));
    }

    public void acceptGroupCall(String room) {
        if (room == null || !room.equals(pendingGroupCallRoom)) {
            return;
        }
        CallType type = pendingGroupCallType;
        pendingGroupCallRoom = null;
        pendingGroupCallType = null;
        joinMeeting(room, type);
    }

    public void rejectGroupCall(String room) {
        if (room == null || !room.equals(pendingGroupCallRoom)) {
            return;
        }
        pendingGroupCallRoom = null;
        pendingGroupCallType = null;
        sendSignal(CallSignal.build(CallSignal.GROUP_CALL_REJECT, room));
    }

    /** Termine l'appel en cours (ou annule un appel qui sonne encore). */
    public void endCall() {
        Call call = currentCall;
        if (call == null) {
            return;
        }
        currentCall = null;
        sendSignal(CallSignal.build(CallSignal.CALL_END));
        stopMedia();
        // Le serveur ne signale la fin de l'appel qu'a l'autre participant.
        listener.onCallEnded(call.getOther(username));
    }

    // ---------- Reunions ----------

    /** Rejoint la reunion (la cree si elle n'existe pas). */
    public void joinMeeting(String room, CallType type) {
        if (currentCall != null || pendingIncoming != null || pendingGroupCallRoom != null
                || groupCallStarting
                || currentMeeting != null) {
            listener.onCallFailed("ALREADY_IN_CALL");
            return;
        }
        sendSignal(CallSignal.build(CallSignal.MEETING_JOIN, room, type.name()));
    }

    public void leaveMeeting() {
        if (currentMeeting != null) {
            sendSignal(CallSignal.build(CallSignal.MEETING_LEAVE));
        }
        currentMeeting = null;
        stopMedia();
    }

    // ---------- Controles ----------

    public void setMicMuted(boolean muted) {
        micMuted = muted;
        AudioHandler a = audio;
        if (a != null) {
            a.setMuted(muted);
        }
    }

    public void setCameraEnabled(boolean enabled) {
        cameraEnabled = enabled;
        VideoHandler v = video;
        if (v != null) {
            v.setEnabled(enabled);
        }
    }

    public boolean isMicMuted() { return micMuted; }
    public boolean isCameraEnabled() { return cameraEnabled; }
    public boolean isConnected() { return connected; }
    public String getUsername() { return username; }
    public Call getCurrentCall() { return currentCall; }
    public Meeting getCurrentMeeting() { return currentMeeting; }

    /** Envoie un paquet audio ou video (utilise en interne, public pour les tests). */
    public void sendMedia(byte type, byte[] data) {
        if (!connected) {
            return;
        }
        try {
            new MediaPacket(type, "", data).writeTo(out);
        } catch (IOException e) {
            disconnect();
        }
    }

    // ---------- Reception ----------

    private void sendSignal(String text) {
        if (!connected) {
            return;
        }
        try {
            MediaPacket.signal(text).writeTo(out);
        } catch (IOException e) {
            disconnect();
        }
    }

    private void readLoop() {
        try {
            while (connected) {
                MediaPacket packet = MediaPacket.readFrom(in);
                if (packet.getType() == MediaPacket.TYPE_SIGNAL) {
                    handleSignal(packet.getText());
                } else {
                    ParticipantStreamManager s = streams;
                    if (s != null) {
                        s.handle(packet);
                    }
                }
            }
        } catch (IOException e) {
            // connexion fermee
        } finally {
            disconnect();
        }
    }

    private void handleSignal(String text) {
        String[] p = CallSignal.parse(text);
        switch (p[0]) {
            case CallSignal.REGISTERED -> listener.onConnected();
            case CallSignal.INCOMING_CALL -> {
                Call c = new Call(p[1], username, CallType.valueOf(p[2]));
                pendingIncoming = c;
                listener.onIncomingCall(c);
            }
            case CallSignal.CALL_ACCEPTED -> {
                Call c = currentCall;
                if (c != null) {
                    c.start();
                    startMedia(c.getType());
                    listener.onCallAccepted(c);
                }
            }
            case CallSignal.CALL_REJECTED -> {
                currentCall = null;
                listener.onCallRejected(p[1]);
            }
            case CallSignal.CALL_ENDED -> {
                currentCall = null;
                pendingIncoming = null;
                stopMedia();
                listener.onCallEnded(p[1]);
            }
            case CallSignal.CALL_TIMED_OUT -> {
                currentCall = null;
                pendingIncoming = null;
                stopMedia();
                listener.onCallFailed("TIMEOUT");
            }
            case CallSignal.CALL_FAILED -> {
                currentCall = null;
                groupCallStarting = false;
                listener.onCallFailed(p[1]);
            }
            case CallSignal.GROUP_CALL_INVITE -> {
                if (p.length < 5) {
                    listener.onError("MALFORMED_GROUP_CALL_INVITE");
                    return;
                }
                try {
                    String groupName = new String(
                            Base64.getUrlDecoder().decode(p[4]), StandardCharsets.UTF_8);
                    CallType type = CallType.valueOf(p[3]);
                    if (currentCall != null || pendingIncoming != null
                            || pendingGroupCallRoom != null || currentMeeting != null) {
                        sendSignal(CallSignal.build(CallSignal.GROUP_CALL_REJECT, p[1]));
                        return;
                    }
                    pendingGroupCallRoom = p[1];
                    pendingGroupCallType = type;
                    listener.onIncomingGroupCall(p[1], p[2], groupName, type);
                } catch (IllegalArgumentException e) {
                    listener.onError("MALFORMED_GROUP_CALL_INVITE");
                }
            }
            case CallSignal.GROUP_CALL_DECLINED -> {
                if (p.length > 2) {
                    listener.onGroupCallDeclined(p[1], p[2]);
                }
            }
            case CallSignal.GROUP_CALL_ENDED -> {
                if (pendingGroupCallRoom != null && pendingGroupCallRoom.equals(p[1])) {
                    pendingGroupCallRoom = null;
                    pendingGroupCallType = null;
                }
                listener.onGroupCallEnded(p.length > 1 ? p[1] : "");
            }
            case CallSignal.MEETING_JOINED -> {
                groupCallStarting = false;
                String displayName = p.length > 4 && !p[4].isEmpty()
                        ? decodeGroupName(p[4])
                        : p[1];
                Meeting m = new Meeting(p[1], CallType.valueOf(p[2]), displayName);
                if (p.length > 3 && !p[3].isEmpty()) {
                    for (String name : p[3].split(",")) {
                        m.addParticipant(name);
                    }
                }
                currentMeeting = m;
                startMedia(m.getType());
                listener.onMeetingJoined(m);
            }
            case CallSignal.PARTICIPANT_JOINED -> {
                Meeting m = currentMeeting;
                if (m != null) {
                    m.addParticipant(p[2]);
                }
                listener.onParticipantJoined(p[1], p[2]);
            }
            case CallSignal.PARTICIPANT_LEFT -> {
                Meeting m = currentMeeting;
                if (m != null) {
                    m.removeParticipant(p[2]);
                }
                ParticipantStreamManager s = streams;
                if (s != null) {
                    s.removeParticipant(p[2]);
                }
                listener.onParticipantLeft(p[1], p[2]);
            }
            case CallSignal.ERROR -> listener.onError(p.length > 1 ? p[1] : "ERROR");
            default -> { }
        }
    }

    private static String decodeGroupName(String encodedName) {
        try {
            return new String(
                    Base64.getUrlDecoder().decode(encodedName), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Malformed group name.", e);
        }
    }

    // ---------- Media ----------

    private synchronized void startMedia(CallType type) {
        if (mediaActive) {
            return;
        }
        mediaActive = true;
        streams = new ParticipantStreamManager(listener::onVideoFrame);

        audio = new AudioHandler();
        audio.setMuted(micMuted);
        try {
            audio.startCapture(data -> sendMedia(MediaPacket.TYPE_AUDIO, data));
        } catch (Exception e) {
            listener.onError("MICROPHONE_UNAVAILABLE: " + e.getMessage());
        }

        if (type == CallType.VIDEO) {
            video = new VideoHandler();
            video.setEnabled(cameraEnabled);
            try {
                video.start(frame -> {
                    listener.onLocalVideoFrame(frame);
                    sendMedia(MediaPacket.TYPE_VIDEO, frame);
                });
            } catch (Exception e) {
                listener.onError("CAMERA_UNAVAILABLE: " + e.getMessage());
            }
        }
    }

    private synchronized void stopMedia() {
        if (!mediaActive) {
            return;
        }
        mediaActive = false;
        if (audio != null) {
            audio.stop();
            audio = null;
        }
        if (video != null) {
            video.stop();
            video = null;
        }
        if (streams != null) {
            streams.stopAll();
            streams = null;
        }
    }
}
