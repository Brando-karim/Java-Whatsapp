package com.whatsapp.model;

import java.time.LocalDateTime;

public record ChatMessageInfo(
        int id,
        int conversationId,
        int senderId,
        int recipientId,
        String senderName,
        String content,
        LocalDateTime sentAt,
        boolean read,
        MessageDeliveryStatus deliveryStatus,
        boolean duplicate) {

    public ChatMessageInfo {
        if (id <= 0 || conversationId <= 0 || senderId <= 0 || recipientId <= 0) {
            throw new IllegalArgumentException("Message and user IDs must be positive.");
        }
        if (senderName == null || senderName.isBlank()) {
            throw new IllegalArgumentException("Sender name must not be blank.");
        }
        if (content == null || sentAt == null || deliveryStatus == null) {
            throw new IllegalArgumentException("Message fields must not be null.");
        }
    }

    public ChatMessageInfo withDeliveryStatus(MessageDeliveryStatus status) {
        return new ChatMessageInfo(
                id,
                conversationId,
                senderId,
                recipientId,
                senderName,
                content,
                sentAt,
                read,
                status,
                duplicate);
    }
}
