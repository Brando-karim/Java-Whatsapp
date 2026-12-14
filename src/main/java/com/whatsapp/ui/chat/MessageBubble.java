package com.whatsapp.ui.chat;

import com.whatsapp.ui.core.ChatMessage;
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

    public static HBox create(ChatMessage message) {
        Label text = new Label(message.text());
        text.setWrapText(true);
        text.setMaxWidth(320);

        Label time = new Label(message.time().format(TIME_FORMAT));
        time.getStyleClass().add("bubble-time");

        VBox bubble = new VBox(2, text, time);
        bubble.getStyleClass().add(message.mine() ? "bubble-mine" : "bubble-other");

        HBox row = new HBox(bubble);
        row.setPadding(new Insets(2, 10, 2, 10));
        row.setAlignment(message.mine() ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
        return row;
    }
}
