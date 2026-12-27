package com.whatsapp.call;

import com.whatsapp.media.MediaPacket;
import com.whatsapp.meeting.Meeting;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Teste la signalisation et le relais media avec un vrai serveur local (port libre). */
class CallServerTest {

    /** Listener qui enregistre les evenements dans une file. */
    static class Recorder implements CallListener {
        final BlockingQueue<String> events = new LinkedBlockingQueue<>();
        final BlockingQueue<Object[]> frames = new LinkedBlockingQueue<>();

        public void onConnected() { events.add("connected"); }
        public void onIncomingCall(Call call) { events.add("incoming:" + call.getCaller() + ":" + call.getType()); }
        public void onCallAccepted(Call call) { events.add("accepted"); }
        public void onCallRejected(String peer) { events.add("rejected:" + peer); }
        public void onCallEnded(String peer) { events.add("ended:" + peer); }
        public void onCallFailed(String reason) { events.add("failed:" + reason); }
        public void onMeetingJoined(Meeting m) { events.add("meeting:" + m.getId() + ":" + m.getParticipantNames()); }
        public void onParticipantJoined(String id, String n) { events.add("joined:" + n); }
        public void onParticipantLeft(String id, String n) { events.add("left:" + n); }
        public void onVideoFrame(String sender, byte[] jpeg) { frames.add(new Object[] {sender, jpeg}); }
        public void onError(String m) { /* micro/camera absents sur la machine de test : on ignore */ }

        String next() throws InterruptedException {
            String e = events.poll(5, TimeUnit.SECONDS);
            assertTrue(e != null, "evenement attendu mais rien recu");
            return e;
        }
    }

    private CallServer server;
    private CallManager alice, bob, carol;
    private Recorder ra, rb, rc;

    private CallManager connect(String name, Recorder r) throws Exception {
        CallManager m = new CallManager(name, r);
        m.connect("localhost", server.getPort());
        assertEquals("connected", r.next());
        return m;
    }

    @BeforeEach
    void setUp() throws Exception {
        server = new CallServer(0, 500);
        server.start();
        ra = new Recorder();
        rb = new Recorder();
        rc = new Recorder();
        alice = connect("alice", ra);
        bob = connect("bob", rb);
    }

    @AfterEach
    void tearDown() {
        alice.disconnect();
        bob.disconnect();
        if (carol != null) {
            carol.disconnect();
        }
        server.stop();
    }

    @Test
    void appelAccepteRelaisPuisFin() throws Exception {
        alice.startCall("bob", CallType.AUDIO);
        assertEquals("incoming:alice:AUDIO", rb.next());

        bob.acceptCall();
        assertEquals("accepted", ra.next());
        assertEquals("accepted", rb.next());

        // une image envoyee par alice arrive chez bob, avec le nom de l'expediteur
        byte[] frame = {1, 2, 3, 4};
        alice.sendMedia(MediaPacket.TYPE_VIDEO, frame);
        Object[] got = rb.frames.poll(5, TimeUnit.SECONDS);
        assertTrue(got != null, "image video non recue");
        assertEquals("alice", got[0]);
        assertArrayEquals(frame, (byte[]) got[1]);

        alice.endCall();
        assertEquals("ended:alice", rb.next());
        assertEquals("ended:bob", ra.next());
        assertNull(alice.getCurrentCall());
    }

    @Test
    void raccrocherCoteDestinataireNotifieLesDeuxClients() throws Exception {
        alice.startCall("bob", CallType.AUDIO);
        assertEquals("incoming:alice:AUDIO", rb.next());
        bob.acceptCall();
        assertEquals("accepted", ra.next());
        assertEquals("accepted", rb.next());

        bob.endCall();
        assertEquals("ended:bob", ra.next());
        assertEquals("ended:alice", rb.next());
        assertNull(bob.getCurrentCall());
    }

    @Test
    void appelRefuse() throws Exception {
        alice.startCall("bob", CallType.AUDIO);
        assertEquals("incoming:alice:AUDIO", rb.next());
        bob.rejectCall();
        assertEquals("rejected:bob", ra.next());
        assertNull(alice.getCurrentCall());
    }

    @Test
    void appelAnnuleQuandCaSonne() throws Exception {
        alice.startCall("bob", CallType.AUDIO);
        assertEquals("incoming:alice:AUDIO", rb.next());
        alice.endCall();
        assertEquals("ended:alice", rb.next());
    }

    @Test
    void appelExpireQuandIlNestPasRepondu() throws Exception {
        alice.startCall("bob", CallType.AUDIO);
        assertEquals("incoming:alice:AUDIO", rb.next());
        assertEquals("failed:TIMEOUT", ra.next());
        assertEquals("failed:TIMEOUT", rb.next());
        assertNull(alice.getCurrentCall());
        assertNull(bob.getCurrentCall());
    }

    @Test
    void deconnexionNotifieLaPartieAutre() throws Exception {
        alice.startCall("bob", CallType.AUDIO);
        assertEquals("incoming:alice:AUDIO", rb.next());
        bob.acceptCall();
        assertEquals("accepted", ra.next());
        assertEquals("accepted", rb.next());

        alice.disconnect();
        assertEquals("ended:alice", rb.next());
    }

    @Test
    void utilisateurHorsLigneEtOccupe() throws Exception {
        alice.startCall("personne", CallType.AUDIO);
        assertEquals("failed:OFFLINE", ra.next());

        alice.startCall("bob", CallType.AUDIO);
        assertEquals("incoming:alice:AUDIO", rb.next());
        carol = connect("carol", rc);
        carol.startCall("bob", CallType.AUDIO);
        assertEquals("failed:BUSY", rc.next());
    }

    @Test
    void reunionTroisParticipants() throws Exception {
        carol = connect("carol", rc);

        alice.joinMeeting("salle1", CallType.AUDIO);
        assertEquals("meeting:salle1:[alice]", ra.next());

        bob.joinMeeting("salle1", CallType.AUDIO);
        assertEquals("meeting:salle1:[alice, bob]", rb.next());
        assertEquals("joined:bob", ra.next());

        carol.joinMeeting("salle1", CallType.AUDIO);
        assertEquals("meeting:salle1:[alice, bob, carol]", rc.next());
        assertEquals("joined:carol", ra.next());
        assertEquals("joined:carol", rb.next());

        // alice envoie une image : bob et carol la recoivent, pas alice
        alice.sendMedia(MediaPacket.TYPE_VIDEO, new byte[] {9});
        assertEquals("alice", rb.frames.poll(5, TimeUnit.SECONDS)[0]);
        assertEquals("alice", rc.frames.poll(5, TimeUnit.SECONDS)[0]);
        assertNull(ra.frames.poll(500, TimeUnit.MILLISECONDS));

        carol.leaveMeeting();
        assertEquals("left:carol", ra.next());
        assertEquals("left:carol", rb.next());
    }
}
