package com.whatsapp.ui.core;

import com.whatsapp.model.MessageDeliveryStatus;

import java.time.LocalDateTime;

/**
 * A message as displayed in the UI.
 * contactKey identifies the other participant or a mock conversation.
 * mine = true if I sent it.
 */
public record ChatMessage(
        String contactKey,
        int peerUserId,
        int messageId,
        int senderId,
        int recipientId,
        String text,
        LocalDateTime time,
        boolean mine,
        boolean read,
        MessageDeliveryStatus deliveryStatus) {

    public ChatMessage {
        if (contactKey == null || text == null || time == null || deliveryStatus == null) {
            throw new IllegalArgumentException("Message fields must not be null.");
        }
    }

    public ChatMessage(String contactKey, String text, LocalDateTime time, boolean mine) {
        this(
                contactKey,
                0,
                0,
                0,
                0,
                text,
                time,
                mine,
                false,
                MessageDeliveryStatus.UNKNOWN);
    }
}
