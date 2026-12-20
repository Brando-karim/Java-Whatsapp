package com.whatsapp.ui.main;

import com.whatsapp.ui.chat.MessageBubble;
import com.whatsapp.ui.core.ChatBackend;
import com.whatsapp.ui.core.ChatMessage;
import com.whatsapp.ui.core.ContactItem;
import com.whatsapp.ui.core.ContactPresence;
import com.whatsapp.ui.group.CreateGroupDialog;
import javafx.application.Platform;
import javafx.concurrent.Task;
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
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Main window: contacts on the left, conversation on the right. */
public class MainView {

    private final BorderPane root = new BorderPane();
    private final ChatBackend backend;
    private final VBox messagesBox = new VBox(4);
    private final Label chatTitle = new Label("Sélectionnez une discussion");
    private final TextField input = new TextField();
    private final Button sendButton = new Button("Envoyer");
    private final ObservableList<ContactItem> contacts = FXCollections.observableArrayList();
    private final Map<Integer, Boolean> presenceOverrides = new HashMap<>();
    private final Label contactsPlaceholder = new Label("Chargement des contacts...");
    private final Set<Integer> visibleMessageIds = new HashSet<>();
    private final Runnable onReauthenticationRequested;
    private ContactItem selected;
    private Label emptyHistoryLabel;
    private boolean disposed;

    public MainView(ChatBackend backend) {
        this(backend, () -> {
        });
    }

    public MainView(ChatBackend backend, Runnable onReauthenticationRequested) {
        this.backend = backend;
        this.onReauthenticationRequested = onReauthenticationRequested;
        root.setLeft(buildLeftPane());
        root.setCenter(buildChatPane());
        // The callback may come from a network thread -> always go through Platform.runLater
        backend.setOnMessageReceived(m -> Platform.runLater(() -> {
            if (!disposed) {
                onMessageReceived(m);
            }
        }));
        backend.setOnPresenceChanged(presence -> Platform.runLater(() -> {
            if (!disposed) {
                onPresenceChanged(presence);
            }
        }));
        backend.setOnConnectionLost(error -> Platform.runLater(() -> {
            if (disposed) {
                return;
            }
            input.setDisable(true);
            sendButton.setDisable(true);
            Label connectionLost = new Label("Connexion au serveur perdue.");
            Button reauthenticate = new Button("Retour à la connexion");
            reauthenticate.setOnAction(event -> onReauthenticationRequested.run());
            messagesBox.getChildren().setAll(connectionLost, reauthenticate);
        }));
    }

    public Parent getRoot() {
        return root;
    }

    public void dispose() {
        if (disposed) {
            return;
        }
        disposed = true;
        backend.setOnMessageReceived(null);
        backend.setOnPresenceChanged(null);
        backend.setOnConnectionLost(null);
    }

    private VBox buildLeftPane() {
        Label me = new Label(backend.getCurrentUserName());
        me.getStyleClass().add("me-label");

        Button newGroupButton = new Button("Nouveau groupe");
        newGroupButton.getStyleClass().add("primary-button");
        newGroupButton.setOnAction(e -> CreateGroupDialog.show(
                root.getScene().getWindow(),
                List.copyOf(contacts),
                (name, members) -> System.out.println(
                        "TODO create group '" + name + "' with " + members.size() + " members")));

        HBox header = new HBox(10, me, newGroupButton);
        header.setPadding(new Insets(10));
        header.getStyleClass().add("left-header");

        ListView<ContactItem> contactList = new ListView<>();
        contactList.setItems(contacts);
        contactList.setPlaceholder(contactsPlaceholder);
        contactList.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(ContactItem contact, boolean empty) {
                super.updateItem(contact, empty);
                setText(empty || contact == null
                        ? null
                        : contact.name() + (contact.online()
                                ? " (en ligne)"
                                : " (hors ligne)"));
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
        loadContacts();
        return left;
    }

    private void loadContacts() {
        Task<List<ContactItem>> task = new Task<>() {
            @Override
            protected List<ContactItem> call() throws Exception {
                return backend.getContacts();
            }
        };
        task.setOnSucceeded(event -> {
            contacts.setAll(task.getValue().stream()
                    .map(this::applyPresenceOverride)
                    .toList());
            contactsPlaceholder.setText(
                    contacts.isEmpty() ? "Aucun contact disponible." : "");
        });
        task.setOnFailed(event -> contactsPlaceholder.setText(
                "Impossible de charger les contacts."));

        Thread loader = new Thread(task, "chat-contacts");
        loader.setDaemon(true);
        loader.start();
    }

    private ContactItem applyPresenceOverride(ContactItem contact) {
        if (contact.userId() == null) {
            return contact;
        }
        Boolean online = presenceOverrides.get(contact.userId());
        return online == null
                ? contact
                : ContactItem.serverUser(contact.userId(), contact.name(), online);
    }

    private void onPresenceChanged(ContactPresence presence) {
        presenceOverrides.put(presence.userId(), presence.online());
        for (int index = 0; index < contacts.size(); index++) {
            ContactItem contact = contacts.get(index);
            if (presence.userId() == contact.userId()) {
                contacts.set(index, ContactItem.serverUser(
                        contact.userId(), contact.name(), presence.online()));
                return;
            }
        }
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
        emptyHistoryLabel = null;
        visibleMessageIds.clear();

        if (!backend.isMessagingEnabled()) {
            messagesBox.getChildren().add(new Label(
                    "La messagerie n'est pas disponible."));
            input.setDisable(true);
            sendButton.setDisable(true);
            return;
        }

        input.setDisable(true);
        sendButton.setDisable(true);
        backend.getHistory(contact).whenComplete((history, failure) ->
                Platform.runLater(() -> {
                    if (selected != contact) {
                        return;
                    }
                    if (failure != null) {
                        messagesBox.getChildren().add(
                                new Label("Impossible de charger l'historique."));
                    } else if (history.isEmpty()) {
                        emptyHistoryLabel =
                                new Label("Aucun message dans cette conversation.");
                        messagesBox.getChildren().add(emptyHistoryLabel);
                    } else {
                        for (ChatMessage message : history) {
                            addMessage(message);
                        }
                    }
                    input.setDisable(false);
                    sendButton.setDisable(false);
                    input.requestFocus();
                }));
    }

    private void send() {
        String text = input.getText().trim();
        ContactItem contact = selected;
        if (text.isEmpty() || contact == null || !backend.isMessagingEnabled()) {
            return;
        }
        input.setDisable(true);
        sendButton.setDisable(true);
        backend.sendMessage(contact, text).whenComplete((message, failure) ->
                Platform.runLater(() -> {
                    if (selected == contact) {
                        if (failure != null) {
                            messagesBox.getChildren().add(
                                    new Label("Le message n'a pas pu être envoyé."));
                        } else {
                            addMessage(message);
                            input.clear();
                        }
                        input.setDisable(false);
                        sendButton.setDisable(false);
                        input.requestFocus();
                    }
                }));
    }

    private void onMessageReceived(ChatMessage message) {
        if (selected != null && isForContact(message, selected)) {
            if (!addMessage(message)) {
                return;
            }
            if (!message.mine()) {
                backend.markRead(message).whenComplete((ignored, failure) -> {
                    if (failure != null) {
                        System.err.println("Unable to update message read status: "
                                + failure.getMessage());
                    }
                });
            }
        }
        // TODO: unread badge / notification for the other conversations
    }

    private boolean addMessage(ChatMessage message) {
        if (message.messageId() > 0 && !visibleMessageIds.add(message.messageId())) {
            return false;
        }
        if (emptyHistoryLabel != null) {
            messagesBox.getChildren().remove(emptyHistoryLabel);
            emptyHistoryLabel = null;
        }
        messagesBox.getChildren().add(MessageBubble.create(message));
        return true;
    }

    private static boolean isForContact(ChatMessage message, ContactItem contact) {
        if (contact.userId() != null) {
            return message.peerUserId() == contact.userId();
        }
        return contact.mockConversationKey() != null
                && contact.mockConversationKey().equals(message.contactKey());
    }
}
