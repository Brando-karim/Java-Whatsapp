package com.whatsapp.call;

import com.whatsapp.media.MediaPacket;
import com.whatsapp.meeting.Meeting;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Serveur d'appels et de reunions (independant du Server de chat).
 *  - signalisation : qui appelle qui, accepter / refuser / terminer, rejoindre / quitter une reunion
 *  - relais des flux audio/video entre les participants
 * Lancer : main() de cette classe. Port par defaut : 6000.
 */
public class CallServer {
    public static final int DEFAULT_PORT = 6000;

    private final int port;
    private final Map<String, Handler> users = new ConcurrentHashMap<>();
    private final Map<String, Meeting> meetings = new ConcurrentHashMap<>();
    private final Object lock = new Object();
    private volatile boolean running;
    private ServerSocket serverSocket;

    public CallServer(int port) {
        this.port = port;
    }

    public static void main(String[] args) throws IOException {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : DEFAULT_PORT;
        CallServer server = new CallServer(port);
        server.start();
        System.out.println("[CallServer] Demarre sur le port " + server.getPort());
    }

    /** Demarre le serveur (retourne immediatement, l'ecoute se fait dans un thread). */
    public void start() throws IOException {
        serverSocket = new ServerSocket(port);
        running = true;
        Thread acceptThread = new Thread(() -> {
            while (running) {
                try {
                    Socket socket = serverSocket.accept();
                    Thread t = new Thread(new Handler(socket), "call-client");
                    t.setDaemon(true);
                    t.start();
                } catch (IOException e) {
                    if (running) {
                        System.err.println("[CallServer] accept : " + e.getMessage());
                    }
                }
            }
        }, "call-server-accept");
        acceptThread.start();
    }

    public int getPort() {
        return serverSocket != null ? serverSocket.getLocalPort() : port;
    }

    public void stop() {
        running = false;
        try {
            if (serverSocket != null) {
                serverSocket.close();
            }
        } catch (IOException ignored) {
            // rien a faire
        }
    }

    // ------------------------------------------------------------------
    // Connexion d'un client
    // ------------------------------------------------------------------

    private class Handler implements Runnable {
        final Socket socket;
        DataInputStream in;
        DataOutputStream out;
        volatile String username;
        volatile Call call;
        volatile Meeting meeting;

        Handler(Socket socket) {
            this.socket = socket;
        }

        @Override
        public void run() {
            try {
                in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
                out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
                while (true) {
                    MediaPacket packet = MediaPacket.readFrom(in);
                    if (packet.getType() == MediaPacket.TYPE_SIGNAL) {
                        handleSignal(this, packet.getText());
                    } else {
                        relay(this, packet);
                    }
                }
            } catch (IOException e) {
                // client deconnecte
            } finally {
                cleanup(this);
            }
        }

        void send(MediaPacket packet) {
            try {
                packet.writeTo(out);
            } catch (IOException e) {
                closeQuietly();
            }
        }

        void sendSignal(String text) {
            send(MediaPacket.signal(text));
        }

        void closeQuietly() {
            try {
                socket.close();
            } catch (IOException ignored) {
                // rien a faire
            }
        }
    }

    // ------------------------------------------------------------------
    // Signalisation
    // ------------------------------------------------------------------

    private void handleSignal(Handler h, String text) {
        String[] p = CallSignal.parse(text);
        synchronized (lock) {
            if (CallSignal.REGISTER.equals(p[0])) {
                register(h, p);
                return;
            }
            if (h.username == null) {
                h.sendSignal(CallSignal.build(CallSignal.ERROR, "NOT_REGISTERED"));
                return;
            }
            switch (p[0]) {
                case CallSignal.CALL_REQUEST -> callRequest(h, p);
                case CallSignal.CALL_ACCEPT -> callAccept(h);
                case CallSignal.CALL_REJECT -> callReject(h);
                case CallSignal.CALL_END -> callEnd(h);
                case CallSignal.MEETING_JOIN -> meetingJoin(h, p);
                case CallSignal.MEETING_LEAVE -> meetingLeave(h);
                default -> h.sendSignal(CallSignal.build(CallSignal.ERROR, "UNKNOWN_COMMAND"));
            }
        }
    }

    private void register(Handler h, String[] p) {
        String name = p.length > 1 ? p[1].trim() : "";
        if (h.username != null || name.isEmpty() || name.contains("|") || name.contains(",")) {
            h.sendSignal(CallSignal.build(CallSignal.ERROR, "INVALID_USERNAME"));
            return;
        }
        if (users.putIfAbsent(name, h) != null) {
            h.sendSignal(CallSignal.build(CallSignal.ERROR, "USERNAME_TAKEN"));
            return;
        }
        h.username = name;
        h.sendSignal(CallSignal.build(CallSignal.REGISTERED, name));
        System.out.println("[CallServer] Connecte : " + name);
    }

    private void callRequest(Handler h, String[] p) {
        if (p.length < 3) {
            h.sendSignal(CallSignal.build(CallSignal.CALL_FAILED, "BAD_REQUEST"));
            return;
        }
        String target = p[1];
        CallType type = parseType(p[2]);
        if (h.call != null || h.meeting != null) {
            h.sendSignal(CallSignal.build(CallSignal.CALL_FAILED, "ALREADY_IN_CALL"));
            return;
        }
        Handler t = users.get(target);
        if (t == null) {
            h.sendSignal(CallSignal.build(CallSignal.CALL_FAILED, "OFFLINE"));
        } else if (t == h) {
            h.sendSignal(CallSignal.build(CallSignal.CALL_FAILED, "SELF"));
        } else if (t.call != null || t.meeting != null) {
            h.sendSignal(CallSignal.build(CallSignal.CALL_FAILED, "BUSY"));
        } else {
            Call c = new Call(h.username, target, type);
            h.call = c;
            t.call = c;
            t.sendSignal(CallSignal.build(CallSignal.INCOMING_CALL, h.username, type.name()));
        }
    }

    private void callAccept(Handler h) {
        Call c = h.call;
        if (c == null || c.getStatus() != CallStatus.EN_ATTENTE || !c.getCallee().equals(h.username)) {
            h.sendSignal(CallSignal.build(CallSignal.ERROR, "NO_PENDING_CALL"));
            return;
        }
        c.start();
        Handler caller = users.get(c.getCaller());
        if (caller != null) {
            caller.sendSignal(CallSignal.build(CallSignal.CALL_ACCEPTED, h.username, c.getType().name()));
        }
        h.sendSignal(CallSignal.build(CallSignal.CALL_ACCEPTED, c.getCaller(), c.getType().name()));
    }

    private void callReject(Handler h) {
        Call c = h.call;
        if (c == null || c.getStatus() != CallStatus.EN_ATTENTE || !c.getCallee().equals(h.username)) {
            return;
        }
        c.refuse();
        Handler caller = users.get(c.getCaller());
        h.call = null;
        if (caller != null) {
            caller.call = null;
            caller.sendSignal(CallSignal.build(CallSignal.CALL_REJECTED, h.username));
        }
    }

    private void callEnd(Handler h) {
        Call c = h.call;
        if (c == null) {
            return;
        }
        c.end();
        h.call = null;
        Handler other = users.get(c.getOther(h.username));
        if (other != null) {
            other.call = null;
            other.sendSignal(CallSignal.build(CallSignal.CALL_ENDED, h.username));
        }
    }

    private void meetingJoin(Handler h, String[] p) {
        String room = p.length > 1 ? p[1].trim() : "";
        if (room.isEmpty() || room.contains("|") || room.contains(",")) {
            h.sendSignal(CallSignal.build(CallSignal.ERROR, "INVALID_MEETING"));
            return;
        }
        if (h.call != null) {
            h.sendSignal(CallSignal.build(CallSignal.ERROR, "ALREADY_IN_CALL"));
            return;
        }
        if (h.meeting != null) {
            h.sendSignal(CallSignal.build(CallSignal.ERROR, "ALREADY_IN_MEETING"));
            return;
        }
        CallType type = p.length > 2 ? parseType(p[2]) : CallType.AUDIO;
        Meeting m = meetings.computeIfAbsent(room, id -> new Meeting(id, type));
        m.addParticipant(h.username);
        h.meeting = m;
        for (String name : m.getParticipantNames()) {
            Handler other = users.get(name);
            if (other != null && other != h) {
                other.sendSignal(CallSignal.build(CallSignal.PARTICIPANT_JOINED, room, h.username));
            }
        }
        h.sendSignal(CallSignal.build(CallSignal.MEETING_JOINED, room, m.getType().name(),
                String.join(",", m.getParticipantNames())));
    }

    private void meetingLeave(Handler h) {
        Meeting m = h.meeting;
        if (m == null) {
            return;
        }
        h.meeting = null;
        m.removeParticipant(h.username);
        for (String name : m.getParticipantNames()) {
            Handler other = users.get(name);
            if (other != null) {
                other.sendSignal(CallSignal.build(CallSignal.PARTICIPANT_LEFT, m.getId(), h.username));
            }
        }
        if (m.isEmpty()) {
            m.close();
            meetings.remove(m.getId(), m);
        }
    }

    private void cleanup(Handler h) {
        synchronized (lock) {
            callEnd(h);
            meetingLeave(h);
            if (h.username != null) {
                users.remove(h.username, h);
                System.out.println("[CallServer] Deconnecte : " + h.username);
            }
        }
        h.closeQuietly();
    }

    // ------------------------------------------------------------------
    // Relais des flux audio/video
    // ------------------------------------------------------------------

    private void relay(Handler h, MediaPacket packet) {
        if (h.username == null) {
            return;
        }
        MediaPacket out = new MediaPacket(packet.getType(), h.username, packet.getTimestamp(), packet.getData());
        Call c = h.call;
        if (c != null) {
            if (c.getStatus() == CallStatus.EN_COURS) {
                Handler other = users.get(c.getOther(h.username));
                if (other != null) {
                    other.send(out);
                }
            }
            return;
        }
        Meeting m = h.meeting;
        if (m != null) {
            for (String name : m.getParticipantNames()) {
                if (!name.equals(h.username)) {
                    Handler other = users.get(name);
                    if (other != null) {
                        other.send(out);
                    }
                }
            }
        }
    }

    private static CallType parseType(String s) {
        try {
            return CallType.valueOf(s);
        } catch (IllegalArgumentException e) {
            return CallType.AUDIO;
        }
    }
}
