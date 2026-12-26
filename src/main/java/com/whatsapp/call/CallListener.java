package com.whatsapp.call;

import com.whatsapp.meeting.Meeting;

/**
 * Evenements envoyes par CallManager. Ils arrivent sur un thread reseau :
 * dans JavaFX, utiliser Platform.runLater(...) pour toucher a l'interface.
 */
public interface CallListener {
    default void onConnected() { }
    default void onDisconnected() { }
    default void onIncomingCall(Call call) { }
    default void onIncomingGroupCall(
            String room, String caller, String groupName, CallType type) { }
    default void onGroupCallDeclined(String room, String participant) { }
    default void onGroupCallEnded(String room) { }
    default void onCallAccepted(Call call) { }
    default void onCallRejected(String peer) { }
    default void onCallEnded(String peer) { }
    default void onCallFailed(String reason) { }
    default void onMeetingJoined(Meeting meeting) { }
    default void onParticipantJoined(String meetingId, String name) { }
    default void onParticipantLeft(String meetingId, String name) { }
    default void onVideoFrame(String sender, byte[] jpeg) { }
    default void onLocalVideoFrame(byte[] jpeg) { }
    default void onError(String message) { }
}
