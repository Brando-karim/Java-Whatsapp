package com.whatsapp.call;

import com.whatsapp.DAO.CreationTables;
import com.whatsapp.DAO.GroupeDAOImpl;
import com.whatsapp.DAO.UtilisateurDAOImpl;
import com.whatsapp.media.MediaPacket;
import com.whatsapp.meeting.Meeting;
import com.whatsapp.model.GroupInfo;
import com.whatsapp.model.StatutUtilisateur;
import com.whatsapp.model.Utilisateur;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import java.nio.file.Path;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ResourceLock(Resources.SYSTEM_PROPERTIES)
class GroupCallServerTest {

    @TempDir
    Path tempDir;

    private String previousDatabasePath;
    private CallServer server;
    private CallManager alice;
    private CallManager bob;
    private CallManager carol;
    private CallManager dave;
    private CallManager mallory;
    private Recorder aliceRecorder;
    private Recorder bobRecorder;
    private Recorder carolRecorder;
    private Recorder daveRecorder;
    private Recorder malloryRecorder;
    private GroupInfo group;

    @BeforeEach
    void setUp() throws Exception {
        previousDatabasePath = System.getProperty("whatsapp.database.path");
        System.setProperty(
                "whatsapp.database.path",
                tempDir.resolve("group-calls.db").toString());
        CreationTables.creerTablesOuLever();

        UtilisateurDAOImpl users = new UtilisateurDAOImpl();
        Utilisateur aliceUser = createUser(users, "Alice");
        Utilisateur bobUser = createUser(users, "Bob");
        Utilisateur carolUser = createUser(users, "Carol");
        Utilisateur daveUser = createUser(users, "Dave");
        createUser(users, "Mallory");
        group = new GroupeDAOImpl().creerGroupe(
                aliceUser.getId(),
                "Weekend crew",
                Set.of(bobUser.getId(), carolUser.getId(), daveUser.getId()));

        server = new CallServer(0);
        server.start();
        aliceRecorder = new Recorder();
        bobRecorder = new Recorder();
        carolRecorder = new Recorder();
        daveRecorder = new Recorder();
        malloryRecorder = new Recorder();
        alice = connect("Alice", aliceRecorder);
        bob = connect("Bob", bobRecorder);
        carol = connect("Carol", carolRecorder);
        dave = connect("Dave", daveRecorder);
        mallory = connect("Mallory", malloryRecorder);
    }

    @AfterEach
    void tearDown() {
        alice.disconnect();
        bob.disconnect();
        carol.disconnect();
        dave.disconnect();
        mallory.disconnect();
        server.stop();
        if (previousDatabasePath == null) {
            System.clearProperty("whatsapp.database.path");
        } else {
            System.setProperty("whatsapp.database.path", previousDatabasePath);
        }
    }

    @Test
    void groupMembersCanJoinOneCallAndReceiveRelayedMedia() throws Exception {
        mallory.startGroupCall(group.id(), CallType.AUDIO);
        assertEquals("failed:NOT_GROUP_MEMBER", malloryRecorder.nextEvent());

        alice.startGroupCall(group.id(), CallType.AUDIO);
        Meeting aliceMeeting = aliceRecorder.nextMeeting();
        Recorder.Invitation bobInvite = bobRecorder.nextInvitation();
        Recorder.Invitation carolInvite = carolRecorder.nextInvitation();
        Recorder.Invitation daveInvite = daveRecorder.nextInvitation();
        assertEquals("Weekend crew", aliceMeeting.getDisplayName());
        assertEquals(bobInvite.room(), carolInvite.room());
        assertEquals(bobInvite.room(), daveInvite.room());
        assertEquals("Weekend crew", bobInvite.groupName());
        assertEquals(CallType.AUDIO, carolInvite.type());

        dave.rejectGroupCall(daveInvite.room());
        assertEquals("declined:Dave", aliceRecorder.nextEvent());
        bob.acceptGroupCall(bobInvite.room());
        Meeting bobMeeting = bobRecorder.nextMeeting();
        assertEquals(aliceMeeting.getId(), bobMeeting.getId());
        assertEquals("joined:Bob", aliceRecorder.nextEvent());

        carol.acceptGroupCall(carolInvite.room());
        Meeting carolMeeting = carolRecorder.nextMeeting();
        assertEquals(aliceMeeting.getId(), carolMeeting.getId());
        assertEquals("joined:Carol", aliceRecorder.nextEvent());
        assertEquals("joined:Carol", bobRecorder.nextEvent());

        byte[] frame = {3, 1, 4, 1, 5};
        alice.sendMedia(MediaPacket.TYPE_VIDEO, frame);
        assertArrayEquals(frame, bobRecorder.nextFrame("Alice"));
        assertArrayEquals(frame, carolRecorder.nextFrame("Alice"));

        bob.leaveMeeting();
        assertEquals("left:Bob", aliceRecorder.nextEvent());
        assertEquals("left:Bob", carolRecorder.nextEvent());
    }

    private CallManager connect(String username, Recorder recorder) throws Exception {
        CallManager manager = new CallManager(username, recorder);
        manager.connect("localhost", server.getPort());
        assertEquals("connected", recorder.nextEvent());
        return manager;
    }

    private static Utilisateur createUser(UtilisateurDAOImpl users, String name)
            throws Exception {
        Utilisateur user = new Utilisateur(
                0,
                name,
                name.toLowerCase() + "@group-test.example",
                "test-password",
                StatutUtilisateur.DECONNECTE);
        users.ajouter(user);
        return user;
    }

    private static final class Recorder implements CallListener {
        private final BlockingQueue<String> events = new LinkedBlockingQueue<>();
        private final BlockingQueue<Meeting> meetings = new LinkedBlockingQueue<>();
        private final BlockingQueue<Invitation> invitations = new LinkedBlockingQueue<>();
        private final BlockingQueue<Object[]> frames = new LinkedBlockingQueue<>();

        @Override
        public void onConnected() {
            events.add("connected");
        }

        @Override
        public void onCallFailed(String reason) {
            events.add("failed:" + reason);
        }

        @Override
        public void onIncomingGroupCall(
                String room, String caller, String groupName, CallType type) {
            invitations.add(new Invitation(room, caller, groupName, type));
        }

        @Override
        public void onMeetingJoined(Meeting meeting) {
            meetings.add(meeting);
        }

        @Override
        public void onParticipantJoined(String meetingId, String name) {
            events.add("joined:" + name);
        }

        @Override
        public void onParticipantLeft(String meetingId, String name) {
            events.add("left:" + name);
        }

        @Override
        public void onGroupCallDeclined(String room, String participant) {
            events.add("declined:" + participant);
        }

        @Override
        public void onVideoFrame(String sender, byte[] jpeg) {
            frames.add(new Object[] {sender, jpeg});
        }

        private String nextEvent() throws InterruptedException {
            String event = events.poll(5, TimeUnit.SECONDS);
            assertNotNull(event, "Expected a call event.");
            return event;
        }

        private Meeting nextMeeting() throws InterruptedException {
            Meeting meeting = meetings.poll(5, TimeUnit.SECONDS);
            assertNotNull(meeting, "Expected a group meeting.");
            return meeting;
        }

        private Invitation nextInvitation() throws InterruptedException {
            Invitation invitation = invitations.poll(5, TimeUnit.SECONDS);
            assertNotNull(invitation, "Expected a group call invitation.");
            return invitation;
        }

        private byte[] nextFrame(String sender) throws InterruptedException {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (System.nanoTime() < deadline) {
                Object[] frame = frames.poll(100, TimeUnit.MILLISECONDS);
                if (frame != null && sender.equals(frame[0])) {
                    return (byte[]) frame[1];
                }
            }
            assertTrue(false, "Expected a video frame from " + sender);
            return new byte[0];
        }

        private record Invitation(
                String room, String caller, String groupName, CallType type) {
        }
    }
}
