package com.whatsapp.ui.call;

import com.whatsapp.call.Call;
import com.whatsapp.call.CallListener;
import com.whatsapp.call.CallManager;
import com.whatsapp.call.CallType;
import com.whatsapp.meeting.Meeting;
import javafx.application.Platform;

import java.io.IOException;
import java.util.function.Consumer;

/**
 * Point d'entree pour l'interface : relie CallManager (reseau) aux fenetres JavaFX.
 *
 * Utilisation depuis le chat :
 *   CallController calls = new CallController("alice", System.out::println);
 *   calls.connect("localhost", CallServer.DEFAULT_PORT);
 *   calls.startCall("bob", CallType.VIDEO);     // bouton "Appel video"
 *   calls.joinMeeting("salle1", CallType.AUDIO);
 */
public class CallController implements CallListener {
    private final String username;
    private final Consumer<String> log;
    private final Consumer<Boolean> connectionStateListener;
    private final CallManager manager;

    // Ces champs ne sont touches que sur le thread JavaFX.
    private CallWindow callWindow;
    private MeetingWindow meetingWindow;
    private IncomingCallDialog incomingDialog;
    private String incomingGroupCallRoom;

    public CallController(String username, Consumer<String> log) {
        this(username, log, connected -> {
        });
    }

    public CallController(
            String username,
            Consumer<String> log,
            Consumer<Boolean> connectionStateListener) {
        this.username = username;
        this.log = log;
        this.connectionStateListener = connectionStateListener;
        this.manager = new CallManager(username, this);
    }

    public void connect(String host, int port) throws IOException {
        manager.connect(host, port);
    }

    public void disconnect() {
        manager.disconnect();
    }

    public void startCall(String peer, CallType type) {
        manager.startCall(peer, type);
        log.accept("Appel de " + peer + " en cours...");
    }

    public void joinMeeting(String room, CallType type) {
        manager.joinMeeting(room, type);
    }

    public void startGroupCall(int groupId, String groupName, CallType type) {
        manager.startGroupCall(groupId, type);
        log.accept("Appel de groupe « " + groupName + " » en cours...");
    }

    public CallManager getManager() {
        return manager;
    }

    // ---------- Evenements du CallManager (thread reseau) ----------

    @Override
    public void onConnected() {
        connectionStateListener.accept(true);
        log.accept("Connecte au serveur d'appels en tant que " + username);
    }

    @Override
    public void onDisconnected() {
        connectionStateListener.accept(false);
        log.accept("Deconnecte du serveur d'appels");
        Platform.runLater(this::closeAllWindows);
    }

    @Override
    public void onIncomingCall(Call call) {
        log.accept("Appel entrant de " + call.getCaller());
        Platform.runLater(() -> {
            incomingDialog = new IncomingCallDialog(call.getCaller(), call.getType());
            incomingDialog.show(manager::acceptCall, manager::rejectCall);
        });
    }

    @Override
    public void onIncomingGroupCall(String room, String caller, String groupName, CallType type) {
        log.accept(caller + " vous invite à appeler le groupe « " + groupName + " »");
        Platform.runLater(() -> {
            incomingGroupCallRoom = room;
            incomingDialog = new IncomingCallDialog(caller, type, groupName);
            incomingDialog.show(
                    () -> {
                        incomingDialog = null;
                        incomingGroupCallRoom = null;
                        manager.acceptGroupCall(room);
                    },
                    () -> {
                        incomingDialog = null;
                        incomingGroupCallRoom = null;
                        manager.rejectGroupCall(room);
                    });
        });
    }

    @Override
    public void onCallAccepted(Call call) {
        String peer = call.getOther(username);
        log.accept("Appel en cours avec " + peer);
        Platform.runLater(() -> {
            if (incomingDialog != null) {
                incomingDialog.dismiss();
                incomingDialog = null;
            }
            callWindow = new CallWindow(peer, call.getType(),
                    () -> { callWindow = null; manager.endCall(); },
                    manager::setMicMuted,
                    enabled -> manager.setCameraEnabled(enabled));
            callWindow.show();
        });
    }

    @Override
    public void onCallRejected(String peer) {
        log.accept(peer + " a refuse l'appel");
    }

    @Override
    public void onCallEnded(String peer) {
        log.accept("Appel termine (" + peer + ")");
        Platform.runLater(() -> {
            if (incomingDialog != null) {
                incomingDialog.dismiss();
                incomingDialog = null;
            }
            if (callWindow != null) {
                callWindow.closeSilently();
                callWindow = null;
            }
        });
    }

    @Override
    public void onCallFailed(String reason) {
        log.accept("Appel impossible : " + friendly(reason));
    }

    @Override
    public void onMeetingJoined(Meeting meeting) {
        String title = meeting.getDisplayName();
        log.accept("Reunion " + title + " rejointe");
        Platform.runLater(() -> {
            if (incomingDialog != null) {
                incomingDialog.dismiss();
                incomingDialog = null;
            }
            incomingGroupCallRoom = null;
            meetingWindow = new MeetingWindow(title, username, meeting.getType(),
                    () -> { meetingWindow = null; manager.leaveMeeting(); },
                    manager::setMicMuted,
                    enabled -> manager.setCameraEnabled(enabled));
            for (String name : meeting.getParticipantNames()) {
                meetingWindow.addParticipant(name);
            }
            meetingWindow.show();
        });
    }

    @Override
    public void onGroupCallDeclined(String room, String participant) {
        log.accept(participant + " a décliné l'appel de groupe");
    }

    @Override
    public void onGroupCallEnded(String room) {
        log.accept("L'appel de groupe n'est plus disponible");
        Platform.runLater(() -> {
            if (room.equals(incomingGroupCallRoom) && incomingDialog != null) {
                incomingDialog.dismiss();
                incomingDialog = null;
                incomingGroupCallRoom = null;
            }
        });
    }

    @Override
    public void onParticipantJoined(String meetingId, String name) {
        log.accept(name + " a rejoint la reunion");
        Platform.runLater(() -> {
            if (meetingWindow != null) {
                meetingWindow.addParticipant(name);
            }
        });
    }

    @Override
    public void onParticipantLeft(String meetingId, String name) {
        log.accept(name + " a quitte la reunion");
        Platform.runLater(() -> {
            if (meetingWindow != null) {
                meetingWindow.removeParticipant(name);
            }
        });
    }

    @Override
    public void onVideoFrame(String sender, byte[] jpeg) {
        CallWindow cw = callWindow;
        MeetingWindow mw = meetingWindow;
        if (cw != null) {
            cw.updateRemote(jpeg);
        } else if (mw != null) {
            mw.updateFrame(sender, jpeg);
        }
    }

    @Override
    public void onLocalVideoFrame(byte[] jpeg) {
        CallWindow cw = callWindow;
        MeetingWindow mw = meetingWindow;
        if (cw != null) {
            cw.updateLocal(jpeg);
        } else if (mw != null) {
            mw.updateFrame(username, jpeg);
        }
    }

    @Override
    public void onError(String message) {
        log.accept("Erreur : " + friendly(message));
    }

    // ---------- Utilitaires ----------

    private void closeAllWindows() {
        if (incomingDialog != null) {
            incomingDialog.dismiss();
            incomingDialog = null;
        }
        if (callWindow != null) {
            callWindow.closeSilently();
            callWindow = null;
        }
        if (meetingWindow != null) {
            meetingWindow.closeSilently();
            meetingWindow = null;
        }
    }

    private static String friendly(String code) {
        if (code.startsWith("MICROPHONE_UNAVAILABLE")) {
            return "microphone indisponible (" + code.substring(code.indexOf(':') + 1).trim() + ")";
        }
        if (code.startsWith("CAMERA_UNAVAILABLE")) {
            return "camera indisponible (" + code.substring(code.indexOf(':') + 1).trim() + ")";
        }
        return switch (code) {
            case "OFFLINE" -> "utilisateur hors ligne";
            case "BUSY" -> "utilisateur occupe";
            case "SELF" -> "vous ne pouvez pas vous appeler vous-meme";
            case "ALREADY_IN_CALL" -> "vous etes deja en communication";
            case "ALREADY_IN_MEETING" -> "vous etes deja dans une reunion";
            case "TIMEOUT" -> "l'appel n'a pas recu de reponse";
            case "INVALID_GROUP" -> "groupe invalide";
            case "GROUP_NOT_FOUND" -> "groupe introuvable";
            case "NOT_GROUP_MEMBER" -> "vous n'êtes pas membre de ce groupe";
            case "GROUP_UNAVAILABLE" -> "groupe indisponible";
            case "GROUP_CALL_ENDED" -> "l'appel de groupe est terminé";
            case "USERNAME_TAKEN" -> "ce nom d'utilisateur est deja connecte";
            case "INVALID_USERNAME" -> "nom d'utilisateur invalide";
            case "INVALID_MEETING" -> "nom de reunion invalide";
            default -> code;
        };
    }
}
