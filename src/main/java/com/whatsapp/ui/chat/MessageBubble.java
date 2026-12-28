package com.whatsapp.ui.chat;

import com.whatsapp.ui.core.ChatMessage;
import com.whatsapp.ui.core.ChatBackend;
import com.whatsapp.protocol.Attachment;
import com.whatsapp.media.VoiceNote;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.time.format.DateTimeFormatter;

/** Factory that builds the visual bubble of a message. */
public final class MessageBubble {

    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm");

    private MessageBubble() {
    }

    public static HBox create(ChatMessage message, VoiceControls voice) {
        return create(message, voice, null);
    }

    public static HBox create(ChatMessage message, VoiceControls voice, ChatBackend backend) {
        Label time = new Label(message.time().format(TIME_FORMAT));
        time.getStyleClass().add("bubble-time");
        HBox timeRow = new HBox(time);
        timeRow.setAlignment(Pos.CENTER_RIGHT);

        VBox bubble = new VBox(4);
        String body = message.text();
        // Incoming group messages include the sender's display name.
        int separator = !message.mine() && message.contactKey().startsWith("group:")
                ? body.lastIndexOf(" · ") : -1;
        String payload = separator < 0 ? body : body.substring(separator + 3);
        boolean audio = VoiceNote.valid(payload);
        Attachment file = backend == null ? null : Attachment.parse(payload);
        boolean media = audio || file != null;
        if (!media || separator >= 0) {
            Label text = new Label(media ? body.substring(0, separator) : body);
            text.setWrapText(true);
            text.setMaxWidth(360);
            text.getStyleClass().add("bubble-text");
            bubble.getChildren().add(text);
        }
        if (audio) bubble.getChildren().add(voice.player(payload));
        if (file != null) bubble.getChildren().add(AttachmentView.card(backend, message.messageId(), file));
        bubble.getChildren().add(timeRow);
        bubble.getStyleClass().add(message.mine() ? "bubble-mine" : "bubble-other");

        HBox row = new HBox(bubble);
        row.setPadding(new Insets(3, 12, 3, 12));
        row.setAlignment(message.mine() ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
        return row;
    }
}
