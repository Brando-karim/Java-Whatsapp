package com.whatsapp.ui.main;

import com.whatsapp.ui.chat.MessageBubble;
import com.whatsapp.ui.contact.AddContactDialog;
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
import javafx.geometry.Pos;
import javafx.scene.layout.Region;
import javafx.scene.shape.Circle;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Main window: contacts on the left, conversation on the right. */
public class MainView {

    private final BorderPane root = new BorderPane();
    private final ChatBackend backend;
    private final VBox messagesBox = new VBox(6);
    private final Label chatTitle = new Label("Sélectionnez une discussion");
    private final Label chatSubtitle = new Label("");
    private final TextField input = new TextField();
    private final Button sendButton = new Button("Envoyer");
    private final ObservableList<ContactItem> contacts = FXCollections.observableArrayList();
    private final Map<Integer, Boolean> presenceOverrides = new HashMap<>();
    private final Label contactsPlaceholder = new Label("Chargement des contacts...");
    private final Label contactFeedbackLabel = new Label();
    private final ListView<ContactItem> contactList = new ListView<>();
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
            connectionLost.getStyleClass().add("error-label");
            Button reauthenticate = new Button("Retour à la connexion");
            reauthenticate.getStyleClass().add("primary-button");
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
        String currentName = backend.getCurrentUserName();
        Label meAvatar = new Label(initialOf(currentName));
        meAvatar.getStyleClass().add("me-avatar");

        Label me = new Label(currentName);
        me.getStyleClass().add("me-label");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button addContactButton = new Button("+ Contact");
        addContactButton.getStyleClass().add("header-button");
        addContactButton.setOnAction(e -> AddContactDialog.show(
                root.getScene().getWindow(),
                backend::addContact,
                this::onContactAdded));

        Button newGroupButton = new Button("Groupe");
        newGroupButton.getStyleClass().add("header-button");
        newGroupButton.setOnAction(e -> CreateGroupDialog.show(
                root.getScene().getWindow(),
                List.copyOf(contacts),
                (name, members) -> System.out.println(
                        "TODO create group '" + name + "' with " + members.size() + " members")));

        HBox header = new HBox(8, meAvatar, me, spacer, addContactButton, newGroupButton);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("left-header");

        contactFeedbackLabel.getStyleClass().add("contact-status-online");
        contactFeedbackLabel.setPadding(new Insets(6, 12, 2, 12));
        contactFeedbackLabel.setVisible(false);
        contactFeedbackLabel.setManaged(false);

        contactList.getStyleClass().add("contact-list");
        contactList.setItems(contacts);
        contactList.setPlaceholder(contactsPlaceholder);
        contactList.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(ContactItem contact, boolean empty) {
                super.updateItem(contact, empty);
                if (empty || contact == null) {
                    setText(null);
                    setGraphic(null);
                    return;
                }
                Label avatar = new Label(initialOf(contact.name()));
                avatar.getStyleClass().add("contact-avatar");

                Label nameLabel = new Label(contact.name());
                nameLabel.getStyleClass().add("contact-name");

                Circle dot = new Circle(4);
                dot.getStyleClass().add(contact.online()
                        ? "status-dot-online"
                        : "status-dot-offline");

                Label statusLabel = new Label(contact.online() ? "En ligne" : "Hors ligne");
                statusLabel.getStyleClass().add(contact.online()
                        ? "contact-status-online"
                        : "contact-status-offline");

                HBox statusRow = new HBox(5, dot, statusLabel);
                statusRow.setAlignment(Pos.CENTER_LEFT);

                VBox textCol = new VBox(2, nameLabel, statusRow);
                textCol.setAlignment(Pos.CENTER_LEFT);

                HBox cellBox = new HBox(10, avatar, textCol);
                cellBox.setAlignment(Pos.CENTER_LEFT);
                cellBox.setPadding(new Insets(4, 4, 4, 4));
                setText(null);
                setGraphic(cellBox);
            }
        });
        contactList.getSelectionModel().selectedItemProperty().addListener((obs, old, contact) -> {
            if (contact != null) {
                openConversation(contact);
            }
        });
        VBox.setVgrow(contactList, Priority.ALWAYS);

        VBox left = new VBox(header, contactFeedbackLabel, contactList);
        left.setPrefWidth(310);
        left.getStyleClass().add("left-pane");
        loadContacts();
        return left;
    }

    private void onContactAdded(ContactItem contact) {
        ContactItem updated = applyPresenceOverride(contact);
        boolean exists = contacts.stream().anyMatch(existing ->
                (updated.userId() != null && updated.userId().equals(existing.userId()))
                        || (updated.mockConversationKey() != null
                                && updated.mockConversationKey().equals(existing.mockConversationKey())));
        if (!exists) {
            contacts.add(updated);
        }
        contactsPlaceholder.setText("");
        contactFeedbackLabel.setText("Contact ajouté : " + updated.name());
        contactFeedbackLabel.setVisible(true);
        contactFeedbackLabel.setManaged(true);
        contactList.getSelectionModel().select(updated);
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
        if (selected != null
                && selected.userId() != null
                && selected.userId() == presence.userId()) {
            selected = ContactItem.serverUser(selected.userId(), selected.name(), presence.online());
            chatSubtitle.setText(presence.online() ? "En ligne" : "Hors ligne");
        }
        for (int index = 0; index < contacts.size(); index++) {
            ContactItem contact = contacts.get(index);
            if (contact.userId() != null && presence.userId() == contact.userId()) {
                contacts.set(index, ContactItem.serverUser(
                        contact.userId(), contact.name(), presence.online()));
                return;
            }
        }
    }

    private BorderPane buildChatPane() {
        chatTitle.getStyleClass().add("chat-title");
        chatSubtitle.getStyleClass().add("chat-subtitle");
        VBox headerTitles = new VBox(2, chatTitle, chatSubtitle);
        HBox header = new HBox(headerTitles);
        header.getStyleClass().add("chat-header");

        messagesBox.getStyleClass().add("messages-box");
        messagesBox.setPadding(new Insets(14, 16, 14, 16));
        ScrollPane scroll = new ScrollPane(messagesBox);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("chat-scroll");
        // auto-scroll to the newest message
        messagesBox.heightProperty().addListener((obs, o, n) -> scroll.setVvalue(1.0));

        input.setPromptText("Tapez un message...");
        input.getStyleClass().add("composer-input");
        input.setDisable(true);
        input.setOnAction(e -> send());
        sendButton.getStyleClass().add("send-button");
        sendButton.setDisable(true);
        sendButton.setOnAction(e -> send());
        HBox.setHgrow(input, Priority.ALWAYS);
        HBox bar = new HBox(10, input, sendButton);
        bar.getStyleClass().add("composer-bar");

        BorderPane chat = new BorderPane();
        chat.getStyleClass().add("chat-pane");
        chat.setTop(header);
        chat.setCenter(scroll);
        chat.setBottom(bar);
        return chat;
    }

    private void openConversation(ContactItem contact) {
        selected = contact;
        chatTitle.setText(contact.name());
        chatSubtitle.setText(contact.online() ? "En ligne" : "Hors ligne");
        messagesBox.getChildren().clear();
        emptyHistoryLabel = null;
        visibleMessageIds.clear();

        if (!backend.isMessagingEnabled()) {
            Label unavailable = new Label("La messagerie n'est pas disponible.");
            unavailable.getStyleClass().add("empty-state-label");
            messagesBox.getChildren().add(unavailable);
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
                        Label error = new Label("Impossible de charger l'historique.");
                        error.getStyleClass().add("error-label");
                        messagesBox.getChildren().add(error);
                    } else if (history.isEmpty()) {
                        emptyHistoryLabel =
                                new Label("Aucun message dans cette conversation.");
                        emptyHistoryLabel.getStyleClass().add("empty-state-label");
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

    private static String initialOf(String name) {
        if (name == null || name.isBlank()) {
            return "?";
        }
        return name.trim().substring(0, 1).toUpperCase();
    }

    private static boolean isForContact(ChatMessage message, ContactItem contact) {
        if (contact.userId() != null) {
            return message.peerUserId() == contact.userId();
        }
        return contact.mockConversationKey() != null
                && contact.mockConversationKey().equals(message.contactKey());
    }
}
