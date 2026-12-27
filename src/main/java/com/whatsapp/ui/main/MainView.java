package com.whatsapp.ui.main;

import com.whatsapp.call.CallServer;
import com.whatsapp.ui.util.Icons;
import com.whatsapp.ui.profile.ProfileView;
import com.whatsapp.ui.profile.Avatars;
import javafx.scene.layout.StackPane;
import com.whatsapp.call.CallType;
import com.whatsapp.call.CallSignal;
import com.whatsapp.network.NetworkConfig;
import com.whatsapp.ui.chat.MessageBubble;
import com.whatsapp.ui.chat.AttachmentView;
import javafx.stage.FileChooser;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import com.whatsapp.ui.util.Styles;
import com.whatsapp.ui.chat.VoiceControls;
import com.whatsapp.ui.call.CallController;
import com.whatsapp.ui.contact.AddContactDialog;
import com.whatsapp.ui.core.ChatBackend;
import com.whatsapp.ui.core.ChatMessage;
import com.whatsapp.ui.core.ContactItem;
import com.whatsapp.ui.core.ContactPresence;
import com.whatsapp.ui.group.CreateGroupDialog;
import com.whatsapp.model.ContactInfo;
import com.whatsapp.model.GroupInfo;
import javafx.application.Platform;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Pos;
import javafx.scene.layout.Region;
import javafx.scene.shape.Circle;

import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Main window: contacts on the left, conversation on the right. */
public class MainView {

    private final BorderPane root = new BorderPane();
    private final VoiceControls voice = new VoiceControls();
    private final ChatBackend backend;
    private final VBox messagesBox = new VBox(6);
    private final StackPane chatAvatar = new StackPane();
    private final Avatars avatars;
    private final BorderPane chat = new BorderPane();
    private final Label chatTitle = new Label("Sélectionnez une discussion");
    private final Label chatSubtitle = new Label("");
    private final Label callStatusLabel = new Label("Appels : connexion…");
    private final Button audioCallButton = new Button("Appel audio");
    private final Button videoCallButton = new Button("Appel vidéo");
    private final Button attach = new Button("Joindre un fichier");
    private final javafx.beans.property.BooleanProperty uploading = new javafx.beans.property.SimpleBooleanProperty();
    private final TextField input = new TextField();
    private final Button sendButton = new Button("Envoyer");
    private final ObservableList<ContactItem> contacts = FXCollections.observableArrayList();
    private final Map<Integer, Boolean> presenceOverrides = new HashMap<>();
    private final Label contactsPlaceholder = new Label("Chargement des contacts...");
    private final Label contactFeedbackLabel = new Label();
    private final ListView<ContactItem> contactList = new ListView<>();
    private final ListView<GroupInfo> groupList = new ListView<>();
    private final ObservableList<GroupInfo> groups = FXCollections.observableArrayList();
    private final TabPane conversationLists = new TabPane();
    private final Tab groupsTab = new Tab("Groupes");
    private final Set<Integer> visibleMessageIds = new HashSet<>();
    private final Runnable onReauthenticationRequested;
    private final CallController callController;
    private ContactItem selected;
    private GroupInfo selectedGroup;
    private Label emptyHistoryLabel;
    private boolean disposed;
    private boolean callServerConnected;

    public MainView(ChatBackend backend) {
        this(backend, () -> {
        });
    }

    public MainView(ChatBackend backend, Runnable onReauthenticationRequested) {
        this.backend = backend;
        avatars = new Avatars(backend);
        this.onReauthenticationRequested = onReauthenticationRequested;
        callController = new CallController(
                backend.getAuthenticatedUser() == null ? backend.getCurrentUserName()
                        : CallSignal.identity(backend.getAuthenticatedUser().id(), backend.getCurrentUserName()),
                this::showCallStatus,
                connected -> Platform.runLater(() -> setCallServerConnected(connected)));
        backend.onContactAdded(contact -> Platform.runLater(() -> {
            if (!disposed) includeContact(contact);
        }));
        backend.onGroupAdded(group -> Platform.runLater(() -> {
            if (!disposed) includeGroup(group);
        }));
        root.setLeft(buildLeftPane());
        root.setCenter(buildChatPane());
        connectToCallServer();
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
            voice.close();
            chat.setVisible(true);
            input.setDisable(true);
            sendButton.setDisable(true);
            Label connectionLost = new Label("Connexion au serveur perdue.");
            connectionLost.getStyleClass().add("error-label");
            Button reauthenticate = new Button("Retour à la connexion");
            reauthenticate.getStyleClass().add("primary-button");
            reauthenticate.setOnAction(event -> onReauthenticationRequested.run());
            messagesBox.getChildren().setAll(connectionLost, reauthenticate);
        }));
        loadGroups();
    }

    public Parent getRoot() {
        return root;
    }

    public void dispose() {
        if (disposed) {
            return;
        }
        disposed = true;
        voice.close();
        avatars.dispose();
        callController.disconnect();
        backend.onContactAdded(null);
        backend.onGroupAdded(null);
        backend.setOnMessageReceived(null);
        backend.setOnPresenceChanged(null);
        backend.setOnConnectionLost(null);
    }

    private VBox buildLeftPane() {
        String currentName = backend.getCurrentUserName();
        Label meAvatar = new Label(initialOf(currentName));
        meAvatar.getStyleClass().add("me-avatar");

        Label me = new Label(currentName);
        me.setMinWidth(0);
        me.getStyleClass().add("me-label");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button addContactButton = new Button("+ Contact");
        addContactButton.getStyleClass().add("header-button");
        addContactButton.setOnAction(e -> AddContactDialog.show(
                root.getScene().getWindow(),
                java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                    try {
                        return backend.getContacts();
                    } catch (IOException ex) {
                        throw new java.util.concurrent.CompletionException(ex);
                    }
                }),
                backend::addContact,
                this::onContactAdded));

        Button newGroupButton = new Button("Groupe");
        newGroupButton.getStyleClass().add("header-button");
        newGroupButton.setOnAction(e -> CreateGroupDialog.show(
                root.getScene().getWindow(),
                contacts.stream().filter(contact -> contact.userId() != null).toList(),
                this::createGroup, avatars));

        Button logout = new Button("Déconnexion");
        logout.getStyleClass().add("header-button");
        logout.setOnAction(e -> onReauthenticationRequested.run());
        Icons.decorate(logout, Icons.EXIT, "Déconnexion");
        Icons.decorate(addContactButton, Icons.CONTACT, "Ajouter un contact");
        Icons.decorate(newGroupButton, Icons.GROUP, "Créer un groupe");
        Label heading = new Label("Discussions");
        heading.getStyleClass().add("section-heading");
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox actions = new HBox(8, heading, gap, addContactButton, newGroupButton);
        actions.getStyleClass().add("left-header");
        logout.getStyleClass().add("logout");
        Label hint = new Label("Voir mon profil");
        hint.getStyleClass().add("contact-status-offline");
        Button profile = new Button("Mon profil", new HBox(12, meAvatar, new VBox(2, me, hint)));
        profile.setContentDisplay(javafx.scene.control.ContentDisplay.GRAPHIC_ONLY);
        profile.setAccessibleText("Mon profil");
        profile.getStyleClass().add("open-profile");
        profile.setMinWidth(0);
        HBox header = new HBox(8, profile, spacer, logout);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("profile-bar");

        var feedbackTimer = new javafx.animation.PauseTransition(javafx.util.Duration.seconds(3));
        feedbackTimer.setOnFinished(e -> contactFeedbackLabel.setVisible(false));
        contactFeedbackLabel.textProperty().addListener((obs, old, value) -> feedbackTimer.playFromStart());
        contactFeedbackLabel.managedProperty().bind(contactFeedbackLabel.visibleProperty());
        contactFeedbackLabel.getStyleClass().add("contact-status-online");
        contactFeedbackLabel.setPadding(new Insets(6, 12, 2, 12));
        contactFeedbackLabel.setVisible(false);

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
                Label avatar = avatars.user(contact.userId(), contact.name(), 42);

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
                groupList.getSelectionModel().clearSelection();
                selectedGroup = null;
                if (selected == null || !java.util.Objects.equals(selected.userId(), contact.userId())
                        || contact.userId() == null) openConversation(contact);
            }
        });
        groupList.setItems(groups);
        groupList.setPlaceholder(new Label("Aucun groupe pour le moment"));
        groupList.getStyleClass().add("contact-list");
        groupList.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(GroupInfo group, boolean empty) {
                super.updateItem(group, empty);
                setText(null);
                if (empty || group == null) {
                    setGraphic(null);
                    return;
                }
                HBox avatar = avatars.group(group);
                Label name = new Label(group.name());
                name.getStyleClass().add("contact-name");
                Label count = new Label(group.members().size() + " membres");
                count.getStyleClass().add("contact-status-offline");
                HBox row = new HBox(12, avatar, new VBox(3, name, count));
                row.setAlignment(Pos.CENTER_LEFT);
                setGraphic(row);
            }
        });
        groupList.getSelectionModel().selectedItemProperty().addListener((obs, old, group) -> {
            if (group != null) {
                contactList.getSelectionModel().clearSelection();
                openGroupConversation(group);
            }
        });
        Tab contactsTab = new Tab("Contacts", contactList);
        contactsTab.setClosable(false);
        groupsTab.setContent(groupList);
        groupsTab.setClosable(false);
        conversationLists.getTabs().setAll(contactsTab, groupsTab);
        VBox.setVgrow(contactList, Priority.ALWAYS);

        VBox.setVgrow(conversationLists, Priority.ALWAYS);
        VBox left = new VBox(actions, contactFeedbackLabel, conversationLists, header);
        left.setPrefWidth(310);
        ProfileView page = new ProfileView(backend, meAvatar, () -> root.setLeft(left));
        profile.setOnAction(e -> root.setLeft(page));
        left.getStyleClass().add("left-pane");
        loadContacts();
        return left;
    }

    private void onContactAdded(ContactItem contact) {
        if (disposed) return;
        includeContact(contact);
        contactFeedbackLabel.setText("Contact ajouté : " + contact.name());
        contactFeedbackLabel.setVisible(true);
        conversationLists.getSelectionModel().select(0);
        contacts.stream().filter(c -> c.userId().equals(contact.userId())).findFirst()
                .ifPresent(contactList.getSelectionModel()::select);
    }

    private void includeContact(ContactItem contact) {
        ContactItem updated = applyPresenceOverride(contact);
        boolean exists = contacts.stream().anyMatch(existing ->
                (updated.userId() != null && updated.userId().equals(existing.userId()))
                        || (updated.mockConversationKey() != null
                                && updated.mockConversationKey().equals(existing.mockConversationKey())));
        if (!exists) {
            contacts.add(updated);
        }
        contactsPlaceholder.setText("");
    }

    private void loadContacts() {
        Task<List<ContactItem>> task = new Task<>() {
            @Override
            protected List<ContactItem> call() throws Exception {
                return backend.savedContacts();
            }
        };
        task.setOnSucceeded(event -> {
            if (disposed) return;
            task.getValue().forEach(this::includeContact);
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
            updateCallButtons();
        }
        for (int index = 0; index < contacts.size(); index++) {
            ContactItem contact = contacts.get(index);
            if (contact.userId() != null && presence.userId() == contact.userId()) {
                contacts.set(index, ContactItem.serverUser(
                        contact.userId(), contact.name(), presence.online()));
                break;
            }
        }
        for (int index = 0; index < groups.size(); index++) {
            GroupInfo group = groups.get(index);
            boolean containsMember = group.members().stream()
                    .anyMatch(member -> member.id() == presence.userId());
            if (!containsMember) {
                continue;
            }
            List<ContactInfo> updatedMembers = group.members().stream()
                    .map(member -> member.id() == presence.userId()
                            ? new ContactInfo(
                                    member.id(), member.displayName(), presence.online())
                            : member)
                    .toList();
            GroupInfo updated = new GroupInfo(group.id(), group.name(), updatedMembers);
            groups.set(index, updated);
            if (selectedGroup != null && selectedGroup.id() == updated.id()) {
                selectedGroup = updated;
                chatSubtitle.setText(updated.members().size() + " membres · "
                        + updated.members().stream().filter(ContactInfo::online).count() + " en ligne");
            }
        }
        updateCallButtons();
    }

    private void showMembers(GroupInfo group) {
        if (group == null) return;
        var dialog = new javafx.scene.control.Dialog<Void>();
        dialog.initOwner(root.getScene().getWindow());
        dialog.setTitle(group.name() + " · Membres");
        ListView<ContactInfo> list = new ListView<>(FXCollections.observableArrayList(group.members()));
        list.getStyleClass().add("contact-list");
        list.setPrefSize(310, Math.min(430, 30 + 62 * group.members().size()));
        list.setCellFactory(view -> new ListCell<>() {
            @Override
            protected void updateItem(ContactInfo member, boolean empty) {
                super.updateItem(member, empty);
                if (empty || member == null) {
                    setGraphic(null);
                    return;
                }
                Label name = new Label(member.displayName());
                name.getStyleClass().add("contact-name");
                HBox row = new HBox(12, avatars.user(member.id(), member.displayName(), 42), name);
                row.setAlignment(Pos.CENTER_LEFT);
                setGraphic(row);
            }
        });
        dialog.getDialogPane().setContent(list);
        dialog.getDialogPane().getButtonTypes().add(javafx.scene.control.ButtonType.CLOSE);
        dialog.getDialogPane().getStylesheets().setAll(root.getScene().getStylesheets());
        dialog.showAndWait();
    }

    private StackPane buildChatPane() {
        chatTitle.getStyleClass().add("chat-title");
        chatSubtitle.getStyleClass().add("chat-subtitle");
        VBox headerTitles = new VBox(2, chatTitle, chatSubtitle);
        callStatusLabel.setMaxWidth(165);
        callStatusLabel.setMinWidth(0);
        callStatusLabel.getStyleClass().add("chat-subtitle");
        audioCallButton.getStyleClass().add("header-button");
        videoCallButton.getStyleClass().add("header-button");
        audioCallButton.setDisable(true);
        videoCallButton.setDisable(true);
        Icons.decorate(audioCallButton, Icons.PHONE, "Appel audio");
        Icons.decorate(videoCallButton, Icons.VIDEO, "Appel vidéo");
        Icons.decorate(sendButton, Icons.SEND, "Envoyer");
        headerTitles.setMinWidth(0);
        chatTitle.setMinWidth(0);
        audioCallButton.setOnAction(event -> startCall(CallType.AUDIO));
        videoCallButton.setOnAction(event -> startCall(CallType.VIDEO));
        Region headerSpacer = new Region();
        HBox.setHgrow(headerSpacer, Priority.ALWAYS);
        HBox header = new HBox(
                12, chatAvatar, headerTitles, headerSpacer, callStatusLabel, audioCallButton, videoCallButton);
        header.setAlignment(Pos.CENTER_LEFT);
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
        Button mic = new Button("Message vocal");
        Icons.decorate(mic, "M8 5a4 4 0 0 1 8 0v6a4 4 0 0 1-8 0Z M5 10v1a7 7 0 0 0 14 0v-1 M12 18v4 M8 22h8",
                "Enregistrer un message vocal");
        mic.getStyleClass().add("header-button");
        mic.disableProperty().bind(input.disabledProperty());
        mic.setOnAction(e -> {
            ContactItem contact = selected;
            GroupInfo group = selectedGroup;
            voice.record(root.getScene().getWindow(), chatTitle.getText()).ifPresent(note -> {
                if (!disposed && !input.isDisabled() && (group != null
                        ? selectedGroup != null && group.id() == selectedGroup.id()
                        : contact != null && sameContact(contact))) send(note, true);
            });
        });
        Icons.decorate(attach, "M20 11L11 20A6 6 0 0 1 2.5 11.5L12 2A4 4 0 0 1 17.7 7.7L8 17.4A2 2 0 0 1 5.2 14.6L14 5.8",
                "Joindre un fichier ou une image (10 Mo maximum)");
        attach.getStyleClass().add("header-button");
        attach.disableProperty().bind(input.disabledProperty().or(uploading));
        attach.setOnAction(event -> chooseAttachment());
        HBox bar = new HBox(10, attach, input, mic, sendButton);
        bar.getStyleClass().add("composer-bar");

        chat.setVisible(false);
        chat.getStyleClass().add("chat-pane");
        chat.setTop(header);
        StackPane conversation = new StackPane(scroll);
        conversation.setBackground(Icons.wallpaper());
        chat.setCenter(conversation);
        chat.setBottom(bar);
        Label welcome = new Label("Vos discussions");
        welcome.getStyleClass().add("section-heading");
        Label hint = new Label("Sélectionnez une discussion ou ajoutez un contact.");
        hint.getStyleClass().add("dialog-hint");
        hint.setWrapText(true);
        VBox start = new VBox(8, welcome, hint);
        start.setAlignment(Pos.CENTER);
        start.getStyleClass().add("welcome");
        start.visibleProperty().bind(chat.visibleProperty().not());
        return new StackPane(start, chat);
    }

    private void openConversation(ContactItem contact) {
        voice.close();
        chat.setVisible(true);
        chatAvatar.getChildren().setAll(avatars.user(contact.userId(), contact.name(), 42));
        selected = contact;
        input.clear();
        updateCallButtons();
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
                    if (!sameContact(contact)) {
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

    private void connectToCallServer() {
        Thread connector = new Thread(() -> {
            try {
                if (backend.callToken() == null) return;
                callController.getManager().connect(
                        NetworkConfig.readHost("localhost"),
                        CallServer.DEFAULT_PORT, backend.callToken());
            } catch (IOException | IllegalArgumentException e) {
                showCallStatus("Appels indisponibles : " + e.getMessage());
            }
        }, "call-server-connect");
        connector.setDaemon(true);
        connector.start();
    }

    private void startCall(CallType type) {
        ContactItem contact = selected;
        GroupInfo group = selectedGroup;
        if (group != null && callServerConnected && hasOnlineGroupMembers(group)) {
            callController.startGroupCall(group.id(), group.name(), type);
            return;
        }
        if (contact == null || contact.userId() == null || !contact.online()
                || !callServerConnected) {
            return;
        }
        callController.startCall(CallSignal.identity(contact.userId(), contact.name()), type);
    }

    private void openGroupConversation(GroupInfo group) {
        if (selectedGroup != null && selectedGroup.id() == group.id()) return;
        voice.close();
        input.clear();
        chat.setVisible(true);
        contactFeedbackLabel.setVisible(false);
        Button members = new Button("", avatars.group(group));
        members.getStyleClass().add("group-members");
        members.setAccessibleText("Voir les membres");
        members.setTooltip(new Tooltip("Voir les membres"));
        members.setOnAction(e -> showMembers(selectedGroup));
        chatAvatar.getChildren().setAll(members);
        selectedGroup = group;
        selected = null;
        updateCallButtons();
        chatTitle.setText(group.name());
        long onlineMembers = group.members().stream()
                .filter(member -> member.online())
                .count();
        chatSubtitle.setText(group.members().size() + " membres · " + onlineMembers + " en ligne");
        messagesBox.getChildren().clear();
        emptyHistoryLabel = null;
        visibleMessageIds.clear();
        input.setDisable(true);
        sendButton.setDisable(true);
        backend.groupChat(group.id(), null).whenComplete((history, failure) ->
                Platform.runLater(() -> {
                    if (disposed || selectedGroup == null || selectedGroup.id() != group.id()) return;
                    if (failure == null) {
                        history.forEach(this::addMessage);
                    } else {
                        messagesBox.getChildren().add(new Label("Historique de groupe indisponible."));
                    }
                    input.setDisable(failure != null);
                    sendButton.setDisable(failure != null);
                }));
    }

    private void createGroup(String name, List<ContactItem> members) {
        List<Integer> memberIds = members.stream()
                .map(ContactItem::userId)
                .filter(java.util.Objects::nonNull)
                .toList();
        backend.createGroup(name, memberIds).whenComplete((group, failure) ->
                Platform.runLater(() -> {
                    if (disposed) {
                        return;
                    }
                    if (failure != null) {
                        showCallStatus("Impossible de créer le groupe : "
                                + failure.getMessage());
                        return;
                    }
                    includeGroup(group);
                    conversationLists.getSelectionModel().select(groupsTab);
                    groupList.getSelectionModel().select(group);
                }));
    }

    private void includeGroup(GroupInfo group) {
        if (groups.stream().noneMatch(g -> g.id() == group.id())) groups.add(group);
    }

    private void loadGroups() {
        backend.getGroups().whenComplete((loadedGroups, failure) ->
                Platform.runLater(() -> {
                    if (disposed) {
                        return;
                    }
                    if (failure != null) {
                        showCallStatus("Impossible de charger les groupes : "
                                + failure.getMessage());
                        return;
                    }
                    loadedGroups.forEach(this::includeGroup);
                }));
    }

    private boolean hasOnlineGroupMembers(GroupInfo group) {
        int currentUserId = backend.getAuthenticatedUser() == null
                ? -1
                : backend.getAuthenticatedUser().id();
        return group.members().stream().anyMatch(member ->
                member.id() != currentUserId && member.online());
    }

    private void setCallServerConnected(boolean connected) {
        callServerConnected = connected;
        updateCallButtons();
    }

    private void updateCallButtons() {
        boolean canCall = callServerConnected
                && ((selected != null && selected.userId() != null && selected.online())
                    || (selectedGroup != null && hasOnlineGroupMembers(selectedGroup)));
        audioCallButton.setDisable(!canCall);
        videoCallButton.setDisable(!canCall);
    }

    private void showCallStatus(String status) {
        Platform.runLater(() -> {
            if (!disposed) {
                callStatusLabel.setTooltip(new Tooltip(status));
                callStatusLabel.setText(status.startsWith("Connecte au serveur")
                        ? "Appels disponibles" : status);
            }
        });
    }

    private boolean sameContact(ContactItem contact) {
        return !disposed && selected != null && (selected == contact || (contact.userId() != null
                && contact.userId().equals(selected.userId())));
    }

    private void chooseAttachment() {
        GroupInfo group = selectedGroup;
        ContactItem contact = selected;
        if (group == null && (contact == null || contact.userId() == null)) return;
        String recipient = chatTitle.getText();
        var chooser = new FileChooser();
        chooser.setTitle("Joindre un fichier ou une image");
        var source = chooser.showOpenDialog(root.getScene().getWindow());
        if (source == null || disposed) return;
        if (!source.isFile() || source.length() > com.whatsapp.protocol.Attachment.MAX_BYTES) {
            attachmentError("Choisissez un fichier de 10 Mo maximum.");
            return;
        }
        var confirm = new Alert(Alert.AlertType.CONFIRMATION, source.getName(), ButtonType.CANCEL, ButtonType.OK);
        confirm.initOwner(root.getScene().getWindow());
        confirm.setTitle("LOQUI - Pièce jointe");
        confirm.setHeaderText("Envoyer ce fichier à " + recipient + " ?");
        ((Button) confirm.getDialogPane().lookupButton(ButtonType.OK)).setText("Envoyer");
        Styles.apply(confirm.getDialogPane().getScene());
        if (confirm.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK || disposed) return;
        sendAttachment(source.toPath(), contact, group);
    }

    private void sendAttachment(java.nio.file.Path path, ContactItem contact, GroupInfo group) {
        uploading.set(true);
        var icon = attach.getGraphic();
        var progress = new javafx.scene.control.ProgressIndicator();
        progress.setPrefSize(20, 20);
        attach.setGraphic(progress);
        int target = group == null ? contact.userId() : group.id();
        java.util.concurrent.CompletableFuture.supplyAsync(() -> {
            try {
                return AttachmentView.prepare(path);
            } catch (IOException e) {
                throw new java.util.concurrent.CompletionException(e);
            }
        }).thenCompose(upload -> backend.sendFile(target, group != null, upload.file(), upload.bytes()))
                .whenComplete((message, error) -> Platform.runLater(() -> {
                    if (disposed) return;
                    attach.setGraphic(icon);
                    uploading.set(false);
                    if (error != null) {
                        attachmentError("Envoi impossible. Vérifiez le nom du fichier, sa taille et votre connexion.");
                    } else if (group == null ? sameContact(contact)
                            : selectedGroup != null && selectedGroup.id() == target) {
                        addMessage(message);
                    }
                }));
    }

    private void attachmentError(String text) {
        var alert = new Alert(Alert.AlertType.ERROR, text);
        alert.initOwner(root.getScene().getWindow());
        alert.setTitle("LOQUI - Pièce jointe");
        alert.setHeaderText(null);
        Styles.apply(alert.getDialogPane().getScene());
        alert.show();
    }

    private void send() {
        send(input.getText().trim(), false);
    }

    private void send(String text, boolean voiceNote) {
        ContactItem contact = selected;
        if (selectedGroup != null && !text.isEmpty()) {
            int id = selectedGroup.id();
            input.setDisable(true);
            sendButton.setDisable(true);
            backend.groupChat(id, text).whenComplete((ack, failure) -> Platform.runLater(() -> {
                if (disposed || selectedGroup == null || selectedGroup.id() != id) return;
                if (failure == null) {
                    ack.forEach(this::addMessage);
                    if (!voiceNote) input.clear();
                } else {
                    messagesBox.getChildren().add(new Label(voiceNote
                            ? "Impossible d’envoyer le message vocal."
                            : "Envoi impossible (4 096 caractères maximum)."));
                }
                input.setDisable(false);
                sendButton.setDisable(false);
                input.requestFocus();
            }));
            return;
        }
        if (text.isEmpty() || contact == null || !backend.isMessagingEnabled()) {
            return;
        }
        input.setDisable(true);
        sendButton.setDisable(true);
        backend.sendMessage(contact, text).whenComplete((message, failure) ->
                Platform.runLater(() -> {
                    if (sameContact(contact)) {
                        if (failure != null) {
                            messagesBox.getChildren().add(
                                    new Label("Le message n'a pas pu être envoyé."));
                        } else {
                            addMessage(message);
                            if (!voiceNote) input.clear();
                        }
                        input.setDisable(false);
                        sendButton.setDisable(false);
                        input.requestFocus();
                    }
                }));
    }

    private void onMessageReceived(ChatMessage message) {
        if (selectedGroup != null && message.contactKey().equals("group:" + selectedGroup.id())) {
            addMessage(message);
            return;
        }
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
        HBox row = MessageBubble.create(message, voice, backend);
        if (!message.mine() && selectedGroup != null) {
            selectedGroup.members().stream().filter(member -> member.id() == message.senderId())
                    .findFirst().ifPresent(member -> {
                        Label photo = avatars.user(member.id(), member.displayName(), 32);
                        photo.setTooltip(new Tooltip(member.displayName()));
                        row.getChildren().addFirst(photo);
                        row.setSpacing(8);
                        row.setAlignment(Pos.BOTTOM_LEFT);
                    });
        }
        messagesBox.getChildren().add(row);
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
