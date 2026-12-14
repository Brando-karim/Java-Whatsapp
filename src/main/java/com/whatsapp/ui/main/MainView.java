package com.whatsapp.ui.main;

import com.whatsapp.ui.chat.MessageBubble;
import com.whatsapp.ui.core.ChatBackend;
import com.whatsapp.ui.core.ChatMessage;
import com.whatsapp.ui.core.ContactItem;
import com.whatsapp.ui.group.CreateGroupDialog;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.time.LocalDateTime;

/** Main window: contacts on the left, conversation on the right. */
public class MainView {

    private final BorderPane root = new BorderPane();
    private final ChatBackend backend;
    private final VBox messagesBox = new VBox(4);
    private final Label chatTitle = new Label("Sélectionnez une discussion");
    private final TextField input = new TextField();
    private final Button sendButton = new Button("Envoyer");
    private ContactItem selected;

    public MainView(ChatBackend backend) {
        this.backend = backend;
        root.setLeft(buildLeftPane());
        root.setCenter(buildChatPane());
        // The callback may come from a network thread -> always go through Platform.runLater
        backend.setOnMessageReceived(m -> Platform.runLater(() -> onMessageReceived(m)));
    }

    public Parent getRoot() {
        return root;
    }

    private VBox buildLeftPane() {
        Label me = new Label(backend.getCurrentUserName());
        me.getStyleClass().add("me-label");

        Button newGroupButton = new Button("Nouveau groupe");
        newGroupButton.getStyleClass().add("primary-button");
        newGroupButton.setOnAction(e -> CreateGroupDialog.show(
                root.getScene().getWindow(),
                backend.getContacts(),
                (name, members) -> System.out.println(
                        "TODO create group '" + name + "' with " + members.size() + " members")));

        HBox header = new HBox(10, me, newGroupButton);
        header.setPadding(new Insets(10));
        header.getStyleClass().add("left-header");

        ListView<ContactItem> contactList = new ListView<>();
        contactList.getItems().addAll(backend.getContacts());
        contactList.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(ContactItem contact, boolean empty) {
                super.updateItem(contact, empty);
                setText(empty || contact == null
                        ? null
                        : contact.name() + (contact.online() ? "   ● en ligne" : ""));
            }
        });
        contactList.getSelectionModel().selectedItemProperty().addListener((obs, old, contact) -> {
            if (contact != null) {
                openConversation(contact);
            }
        });
        VBox.setVgrow(contactList, Priority.ALWAYS);

        VBox left = new VBox(header, contactList);
        left.setPrefWidth(280);
        return left;
    }

    private BorderPane buildChatPane() {
        HBox header = new HBox(chatTitle);
        header.getStyleClass().add("chat-header");

        messagesBox.getStyleClass().add("messages-box");
        messagesBox.setPadding(new Insets(10));
        ScrollPane scroll = new ScrollPane(messagesBox);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("chat-scroll");
        // auto-scroll to the newest message
        messagesBox.heightProperty().addListener((obs, o, n) -> scroll.setVvalue(1.0));

        input.setPromptText("Tapez un message");
        input.setDisable(true);
        input.setOnAction(e -> send());
        sendButton.getStyleClass().add("primary-button");
        sendButton.setDisable(true);
        sendButton.setOnAction(e -> send());
        HBox.setHgrow(input, Priority.ALWAYS);
        HBox bar = new HBox(8, input, sendButton);
        bar.setPadding(new Insets(10));

        BorderPane chat = new BorderPane();
        chat.setTop(header);
        chat.setCenter(scroll);
        chat.setBottom(bar);
        return chat;
    }

    private void openConversation(ContactItem contact) {
        selected = contact;
        chatTitle.setText(contact.name());
        messagesBox.getChildren().clear();
        for (ChatMessage m : backend.getHistory(contact.phone())) {
            messagesBox.getChildren().add(MessageBubble.create(m));
        }
        input.setDisable(false);
        sendButton.setDisable(false);
        input.requestFocus();
    }

    private void send() {
        String text = input.getText().trim();
        if (text.isEmpty() || selected == null) {
            return;
        }
        backend.sendMessage(selected.phone(), text);
        messagesBox.getChildren().add(
                MessageBubble.create(new ChatMessage(selected.phone(), text, LocalDateTime.now(), true)));
        input.clear();
    }

    private void onMessageReceived(ChatMessage message) {
        // already on the JavaFX thread here
        if (selected != null && selected.phone().equals(message.contactPhone())) {
            messagesBox.getChildren().add(MessageBubble.create(message));
        }
        // TODO: unread badge / notification for the other conversations
    }
}
