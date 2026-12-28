package com.whatsapp.call;

import com.whatsapp.DAO.GroupeDAOImpl;
import com.whatsapp.media.MediaPacket;
import com.whatsapp.meeting.Meeting;
import com.whatsapp.model.ContactInfo;
import com.whatsapp.model.GroupInfo;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Serveur d'appels et de reunions (independant du Server de chat).
 *  - signalisation : qui appelle qui, accepter / refuser / terminer, rejoindre / quitter une reunion
 *  - relais des flux audio/video entre les participants
 * Lancer : main() de cette classe. Port par defaut : 6000.
 */
public class CallServer {
    public static final int DEFAULT_PORT = 6000;
    public static final long DEFAULT_CALL_TIMEOUT_MILLIS = 30_000L;

    private final int port;
    private final com.whatsapp.server.ClientManager sessions;
    private final long callTimeoutMillis;
    private final Map<String, Handler> users = new ConcurrentHashMap<>();
    private final Map<String, Meeting> meetings = new ConcurrentHashMap<>();
    private final Map<String, GroupCallSession> groupCalls = new ConcurrentHashMap<>();
    private final Map<String, GroupCallSession> pendingGroupInvites = new ConcurrentHashMap<>();
    private final GroupeDAOImpl groupDAO = new GroupeDAOImpl();
    private final Map<String, ScheduledFuture<?>> pendingCallTimeouts = new ConcurrentHashMap<>();
    private final Object lock = new Object();
    private volatile boolean running;
    private ServerSocket serverSocket;
    private ScheduledExecutorService timeoutExecutor;

    public CallServer(int port) {
        this(port, DEFAULT_CALL_TIMEOUT_MILLIS);
    }

    public CallServer(int port, long callTimeoutMillis) {
        this(port, callTimeoutMillis, null);
    }

    public CallServer(int port, long callTimeoutMillis, com.whatsapp.server.ClientManager sessions) {
        this.sessions = sessions;
        this.port = port;
        if (callTimeoutMillis < 1) {
            throw new IllegalArgumentException("Call timeout must be positive.");
        }
        this.callTimeoutMillis = callTimeoutMillis;
    }

    public static void main(String[] args) throws IOException {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : DEFAULT_PORT;
        CallServer server = new CallServer(port);
        // The standalone demo has no authenticated chat sessions.
        server.start(java.net.InetAddress.getLoopbackAddress());
        System.out.println("[CallServer] Demarre sur le port " + server.getPort());
    }

    /** Demarre le serveur (retourne immediatement, l'ecoute se fait dans un thread). */
    public void start() throws IOException {
        start(null);
    }

    public void start(java.net.InetAddress address) throws IOException {
        serverSocket = new ServerSocket(port, 50, address);
        running = true;
        timeoutExecutor = Executors.newScheduledThreadPool(1,
                runnable -> {
                    Thread thread = new Thread(runnable, "call-server-timeout");
                    thread.setDaemon(true);
                    return thread;
                });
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
        synchronized (lock) {
            for (ScheduledFuture<?> timeout : pendingCallTimeouts.values()) {
                timeout.cancel(false);
            }
            pendingCallTimeouts.clear();
        }
        if (timeoutExecutor != null) {
            timeoutExecutor.shutdownNow();
        }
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
                case CallSignal.GROUP_CALL_START -> groupCallStart(h, p);
                case CallSignal.GROUP_CALL_REJECT -> groupCallReject(h, p);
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
        if (sessions != null) {
            int id;
            try {
                id = Integer.parseInt(name.substring(name.lastIndexOf('#') + 1));
            } catch (NumberFormatException invalid) {
                id = -1;
            }
            var session = sessions.getClient(id);
            if (p.length != 3 || session == null || users.containsKey(name)
                    || !session.attachCall(name, p[2], h.socket)) {
                h.sendSignal(CallSignal.build(CallSignal.ERROR, "INVALID_SESSION"));
                h.closeQuietly();
                return;
            }
        }
        if (users.putIfAbsent(name, h) != null) {
            h.sendSignal(CallSignal.build(CallSignal.ERROR, "USERNAME_TAKEN"));
            return;
        }
        h.username = name;
        h.sendSignal(CallSignal.build(CallSignal.REGISTERED, name));
        for (GroupCallSession session : groupCalls.values()) {
            if (session.members.contains(name)
                    && !session.meeting.getParticipantNames().contains(name)
                    && !pendingGroupInvites.containsKey(name)) {
                inviteToGroupCall(session, h);
            }
        }
        System.out.println("[CallServer] Connecte : " + name);
    }

    private void groupCallStart(Handler h, String[] p) {
        if (sessions == null) {
            h.sendSignal(CallSignal.build(CallSignal.CALL_FAILED, "AUTH_REQUIRED"));
            return;
        }
        if (p.length < 3) {
            h.sendSignal(CallSignal.build(CallSignal.CALL_FAILED, "BAD_REQUEST"));
            return;
        }
        int groupId;
        CallType type;
        try {
            groupId = Integer.parseInt(p[1]);
            type = CallType.valueOf(p[2]);
            if (groupId <= 0) {
                throw new IllegalArgumentException("Invalid group ID.");
            }
        } catch (IllegalArgumentException e) {
            h.sendSignal(CallSignal.build(CallSignal.CALL_FAILED, "INVALID_GROUP"));
            return;
        }
        if (h.call != null || h.meeting != null || pendingGroupInvites.containsKey(h.username)) {
            h.sendSignal(CallSignal.build(CallSignal.CALL_FAILED, "ALREADY_IN_CALL"));
            return;
        }

        GroupInfo group;
        try {
            group = groupDAO.rechercherInfos(groupId);
        } catch (java.sql.SQLException e) {
            System.err.println("Could not load group " + groupId + " for calling: "
                    + e.getMessage());
            h.sendSignal(CallSignal.build(CallSignal.CALL_FAILED, "GROUP_UNAVAILABLE"));
            return;
        }
        if (group == null) {
            h.sendSignal(CallSignal.build(CallSignal.CALL_FAILED, "GROUP_NOT_FOUND"));
            return;
        }

        Set<String> members = new HashSet<>();
        boolean callerIsMember = false;
        for (ContactInfo member : group.members()) {
            String identity = CallSignal.identity(member.id(), member.displayName());
            members.add(identity);
            callerIsMember |= identity.equals(h.username);
        }
        if (!callerIsMember) {
            h.sendSignal(CallSignal.build(CallSignal.CALL_FAILED, "NOT_GROUP_MEMBER"));
            return;
        }

        String room = "group-" + groupId + "-" + UUID.randomUUID();
        Meeting meeting = new Meeting(room, type, group.name());
        meeting.addParticipant(h.username);
        GroupCallSession session = new GroupCallSession(
                room, group.name(), type, members, meeting);
        groupCalls.put(room, session);
        meetings.put(room, meeting);
        h.meeting = meeting;
        sendMeetingJoined(h, session);

        for (String memberName : members) {
            if (memberName.equals(h.username)) {
                continue;
            }
            Handler member = users.get(memberName);
            if (member != null && member.call == null && member.meeting == null
                    && !pendingGroupInvites.containsKey(memberName)) {
                inviteToGroupCall(session, member);
            }
        }
    }

    private void inviteToGroupCall(GroupCallSession session, Handler member) {
        if (!session.members.contains(member.username)
                || session.meeting.getParticipantNames().contains(member.username)
                || pendingGroupInvites.putIfAbsent(member.username, session) != null) {
            return;
        }
        session.pendingMembers.add(member.username);
        String encodedName = Base64.getUrlEncoder().withoutPadding().encodeToString(
                session.groupName.getBytes(StandardCharsets.UTF_8));
        member.sendSignal(CallSignal.build(
                CallSignal.GROUP_CALL_INVITE,
                session.room,
                session.meeting.getParticipantNames().get(0),
                session.type.name(),
                encodedName));
    }

    private void groupCallReject(Handler h, String[] p) {
        GroupCallSession session = pendingGroupInvites.remove(h.username);
        if (session == null || (p.length > 1 && !session.room.equals(p[1]))) {
            return;
        }
        session.pendingMembers.remove(h.username);
        String callerName = session.meeting.getParticipantNames().get(0);
        Handler caller = users.get(callerName);
        if (caller != null) {
            caller.sendSignal(CallSignal.build(
                    CallSignal.GROUP_CALL_DECLINED, session.room, h.username));
        }
    }

    private void sendMeetingJoined(Handler h, GroupCallSession session) {
        String encodedName = Base64.getUrlEncoder().withoutPadding().encodeToString(
                session.groupName.getBytes(StandardCharsets.UTF_8));
        h.sendSignal(CallSignal.build(
                CallSignal.MEETING_JOINED,
                session.room,
                session.type.name(),
                String.join(",", session.meeting.getParticipantNames()),
                encodedName));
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
            scheduleCallTimeout(h, t, c);
        }
    }

    private void scheduleCallTimeout(Handler caller, Handler callee, Call call) {
        ScheduledExecutorService executor = timeoutExecutor;
        if (executor == null) {
            return;
        }
        ScheduledFuture<?> future = executor.schedule(() -> {
            synchronized (lock) {
                pendingCallTimeouts.remove(call.getId());
                if (call.getStatus() != CallStatus.EN_ATTENTE) {
                    return;
                }
                call.expire();
                if (caller.call == call) {
                    caller.call = null;
                }
                if (callee.call == call) {
                    callee.call = null;
                }
                caller.sendSignal(CallSignal.build(CallSignal.CALL_TIMED_OUT, callee.username));
                callee.sendSignal(CallSignal.build(CallSignal.CALL_TIMED_OUT, caller.username));
            }
        }, callTimeoutMillis, TimeUnit.MILLISECONDS);
        pendingCallTimeouts.put(call.getId(), future);
    }

    private void cancelCallTimeout(Call call) {
        ScheduledFuture<?> timeout = pendingCallTimeouts.remove(call.getId());
        if (timeout != null) {
            timeout.cancel(false);
        }
    }

    private void callAccept(Handler h) {
        Call c = h.call;
        if (c == null || c.getStatus() != CallStatus.EN_ATTENTE || !c.getCallee().equals(h.username)) {
            h.sendSignal(CallSignal.build(CallSignal.ERROR, "NO_PENDING_CALL"));
            return;
        }
        c.start();
        cancelCallTimeout(c);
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
        cancelCallTimeout(c);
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
        if (c.getStatus() == CallStatus.EN_ATTENTE) {
            c.cancel();
        } else {
            c.end();
        }
        cancelCallTimeout(c);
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
        GroupCallSession groupSession = groupCalls.get(room);
        if (room.startsWith("group-") && groupSession == null) {
            h.sendSignal(CallSignal.build(CallSignal.ERROR, "GROUP_CALL_ENDED"));
            return;
        }
        if (groupSession != null && !groupSession.members.contains(h.username)) {
            h.sendSignal(CallSignal.build(CallSignal.ERROR, "NOT_GROUP_MEMBER"));
            return;
        }
        CallType type = groupSession != null
                ? groupSession.type
                : p.length > 2 ? parseType(p[2]) : CallType.AUDIO;
        Meeting m = meetings.computeIfAbsent(
                room, id -> new Meeting(id, type));
        m.addParticipant(h.username);
        h.meeting = m;
        if (groupSession != null) {
            pendingGroupInvites.remove(h.username, groupSession);
            groupSession.pendingMembers.remove(h.username);
        }
        for (String name : m.getParticipantNames()) {
            Handler other = users.get(name);
            if (other != null && other != h) {
                other.sendSignal(CallSignal.build(CallSignal.PARTICIPANT_JOINED, room, h.username));
            }
        }
        if (groupSession != null) {
            sendMeetingJoined(h, groupSession);
        } else {
            h.sendSignal(CallSignal.build(CallSignal.MEETING_JOINED, room, m.getType().name(),
                    String.join(",", m.getParticipantNames())));
        }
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
            GroupCallSession session = groupCalls.remove(m.getId());
            if (session != null) {
                for (String memberName : session.pendingMembers) {
                    pendingGroupInvites.remove(memberName, session);
                    Handler member = users.get(memberName);
                    if (member != null) {
                        member.sendSignal(CallSignal.build(
                                CallSignal.GROUP_CALL_ENDED, session.room));
                    }
                }
                session.pendingMembers.clear();
            }
        }
    }

    private void cleanup(Handler h) {
        synchronized (lock) {
            if (h.username != null) groupCallReject(h, new String[] {CallSignal.GROUP_CALL_REJECT});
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

    private static final class GroupCallSession {
        private final String room;
        private final String groupName;
        private final CallType type;
        private final Set<String> members;
        private final Set<String> pendingMembers = new HashSet<>();
        private final Meeting meeting;

        private GroupCallSession(
                String room,
                String groupName,
                CallType type,
                Set<String> members,
                Meeting meeting) {
            this.room = room;
            this.groupName = groupName;
            this.type = type;
            this.members = Set.copyOf(members);
            this.meeting = meeting;
        }
    }
}
