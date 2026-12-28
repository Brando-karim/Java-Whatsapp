package com.whatsapp.server;

import com.whatsapp.DAO.Passwords;
import com.whatsapp.DAO.MessageDAOImpl;
import com.whatsapp.DAO.GroupeDAOImpl;
import com.whatsapp.DAO.UtilisateurDAOImpl;
import com.whatsapp.model.ChatMessageInfo;
import com.whatsapp.model.ContactInfo;
import com.whatsapp.model.GroupInfo;
import com.whatsapp.model.Message;
import com.whatsapp.model.MessageDeliveryStatus;
import com.whatsapp.model.StatutUtilisateur;
import com.whatsapp.model.Utilisateur;
import com.whatsapp.protocol.AuthenticationProtocol;
import com.whatsapp.protocol.ChatProtocol;
import com.whatsapp.protocol.Attachment;
import com.whatsapp.DAO.FichierDAOImpl;
import java.io.ByteArrayOutputStream;
import com.whatsapp.protocol.ContactProtocol;
import com.whatsapp.protocol.DataProtocol;

import java.io.IOException;
import java.io.PrintWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.UUID;

public class ClientHandler implements Runnable {

    private static final DateTimeFormatter LEGACY_DATE_FORMAT =
            DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    private final Socket clientSocket;
    private final ClientManager clientManager;
    private final UtilisateurDAOImpl utilisateurDAO = new UtilisateurDAOImpl();
    private final MessageDAOImpl messageDAO = new MessageDAOImpl();
    private final GroupeDAOImpl groupeDAO = new GroupeDAOImpl();

    private final Set<Integer> watchedAvatars = new java.util.HashSet<>();
    private final String callToken = UUID.randomUUID().toString();

    private Socket callSocket;

    public synchronized boolean attachCall(String name, String token, Socket socket) {
        if (!jsonMessagingProtocol || !callToken.equals(token)
                || !com.whatsapp.call.CallSignal.identity(userId, username).equals(name)) return false;
        callSocket = socket;
        return true;
    }

    private synchronized void closeCalls() {
        jsonMessagingProtocol = false;
        if (callSocket != null) {
            try {
                callSocket.close();
            } catch (IOException ignored) {}
        }
    }

    private String username;
    private int userId;
    private PrintWriter output;
    private boolean registered;
    private volatile boolean protocolReady;
    private volatile boolean structuredProtocol;
    private volatile boolean jsonMessagingProtocol;
    private Utilisateur utilisateur;

    public ClientHandler(Socket socket, ClientManager clientManager) {
        this.clientSocket = socket;
        this.clientManager = clientManager;
    }

    public String getUsername() {
        return username;
    }

    public boolean supportsStructuredProtocol() {
        return structuredProtocol;
    }

    public boolean supportsJsonMessagingProtocol() {
        return jsonMessagingProtocol;
    }

    public synchronized boolean sendMessage(String message) {
        if (output == null || clientSocket.isClosed()) {
            return false;
        }

        output.println(message);
        if (output.checkError()) {
            System.out.println("Erreur d'envoi vers l'utilisateur ID " + userId);
            try {
                clientSocket.close();
            } catch (IOException e) {
                System.out.println("Erreur lors de la fermeture du socket : " + e.getMessage());
            }
            return false;
        }
        return true;
    }

    public synchronized boolean sendPresence(String message) {
        return !jsonMessagingProtocol || sendMessage(message);
    }

    public synchronized boolean sendToReadyClient(String message) {
        return protocolReady && sendMessage(message);
    }

    private synchronized boolean enableStructuredProtocol() {
        if (!sendMessage(ChatProtocol.READY)) {
            return false;
        }
        structuredProtocol = true;
        protocolReady = true;
        return true;
    }

    private synchronized boolean enableJsonMessagingProtocol() {
        if (!sendMessage(ChatProtocol.JSON_READY)) {
            return false;
        }
        structuredProtocol = true;
        jsonMessagingProtocol = true;
        protocolReady = true;
        return true;
    }

    @Override
    public void run() {
        try (
                BoundedSocketLineReader input =
                        new BoundedSocketLineReader(new java.io.BufferedInputStream(clientSocket.getInputStream()));
                PrintWriter writer = new PrintWriter(
                        clientSocket.getOutputStream(), true, StandardCharsets.UTF_8)) {
            output = writer;

            clientSocket.setSoTimeout(15000);
            String firstAuthenticationLine = input.readLine();
            String email;
            String password;
            boolean structuredAuthentication =
                    firstAuthenticationLine != null
                            && firstAuthenticationLine.trim().startsWith("{");
            AuthenticationProtocol.Request authRequest = null;
            if (structuredAuthentication) {
                try {
                    authRequest = AuthenticationProtocol.decodeRequest(firstAuthenticationLine);
                } catch (IOException e) {
                    sendMessage(AuthenticationProtocol.encodeError(
                            "MALFORMED_REQUEST",
                            "Malformed authentication request."));
                    return;
                }
                email = authRequest.email();
                password = authRequest.password();
            } else {
                email = firstAuthenticationLine;
                password = input.readLine();
            }
            if (email == null || password == null || email.isBlank() || password.isBlank()) {
                sendAuthenticationFailure(
                        structuredAuthentication,
                        "INVALID_CREDENTIALS",
                        "Identifiants invalides.");
                return;
            }

            if (authRequest != null && authRequest.register()) {
                if (!registerAccount(authRequest)) return;
            } else {
                utilisateur = email.contains("@")
                        ? utilisateurDAO.rechercherParEmail(email.trim())
                        : utilisateurDAO.rechercherParTelephone(email);
            }
            if (utilisateur == null) {
                sendAuthenticationFailure(
                        structuredAuthentication,
                        "UNKNOWN_EMAIL",
                        "Cet email n'est pas enregistré.");
                return;
            }
            if ((authRequest == null || !authRequest.register())
                    && !Passwords.matches(password, utilisateur.getMotdepasse())) {
                sendAuthenticationFailure(
                        structuredAuthentication,
                        "INCORRECT_PASSWORD",
                        "Mot de passe incorrect.");
                return;
            }

            clientSocket.setSoTimeout(0);
            userId = utilisateur.getId();
            username = utilisateur.getNom();
            boolean added;
            try {
                added = clientManager.addClient(userId, this, () -> {
                    try {
                        utilisateurDAO.modifierStatut(userId, StatutUtilisateur.CONNECTE);
                    } catch (SQLException e) {
                        throw new UserStatusUpdateException(e);
                    }
                });
            } catch (UserStatusUpdateException e) {
                System.err.println("Could not mark user " + userId
                        + " connected: " + e.getCause().getMessage());
                sendAuthenticationFailure(
                        structuredAuthentication,
                        "SERVER_ERROR",
                        "Unable to update the account connection status.");
                return;
            }
            if (!added) {
                sendAuthenticationFailure(
                        structuredAuthentication,
                        "ALREADY_CONNECTED",
                        "Utilisateur déjà connecté.");
                return;
            }

            registered = true;
            if (structuredAuthentication) {
                sendMessage(AuthenticationProtocol.encodeSuccess(
                        userId, username, utilisateur.getEmail() == null ? utilisateur.getTelephone()
                                : utilisateur.getEmail(), callToken));
            } else {
                sendMessage("Bienvenue " + username + " !");
            }
            clientManager.broadcastToReadyClients(
                    "[INFO] " + username + " a rejoint le serveur.",
                    this);

            String command;
            while ((command = input.readLine()) != null) {
                if (ChatProtocol.HELLO.equals(command)) {
                    if (!enableStructuredProtocol()) {
                        return;
                    }
                } else if (ChatProtocol.JSON_HELLO.equals(command)) {
                    structuredProtocol = true;
                    if (!enableJsonMessagingProtocol()) {
                        return;
                    }
                    clientManager.publishPresence(userId, this, true);
                } else if (jsonMessagingProtocol && command.startsWith("FILE_")) {
                    handleFile(command);
                } else if (ChatProtocol.isJsonSendRequest(command)) {
                    handleJsonMessageRequest(command);
                } else if (DataProtocol.isJsonFrame(command)) {
                    handleDataRequest(command);
                } else if (command.equalsIgnoreCase("/contacts")) {
                    sendContacts();
                } else if (command.equalsIgnoreCase("/users")) {
                    sendMessage("Utilisateurs connectés : "
                            + clientManager.getConnectedUsernames());
                } else if (command.startsWith("CHAT_SEND|")) {
                    handleStructuredSend(command);
                } else if (command.startsWith("CHAT_HISTORY|")) {
                    handleStructuredHistory(command);
                } else if (command.startsWith("CHAT_READ|")) {
                    handleStructuredRead(command);
                } else if (command.startsWith("/msg ")) {
                    handleLegacySend(command);
                } else if (command.equalsIgnoreCase("/unread")) {
                    sendUnreadMessages();
                } else if (command.startsWith("/history ")) {
                    sendLegacyHistory(command);
                } else if (command.equalsIgnoreCase("exit")) {
                    break;
                } else {
                    sendMessage("Commande inconnue.");
                }
            }
        } catch (IOException e) {
            System.out.println("Erreur client : " + e.getMessage());
        } finally {
            disconnect();
        }
    }

    private boolean registerAccount(AuthenticationProtocol.Request request) {
        String email = request.email().strip().toLowerCase(java.util.Locale.ROOT);
        String error = AuthenticationProtocol.validationError(
                request.name(), email, request.phone(), request.password());
        if (error != null) {
            sendMessage(AuthenticationProtocol.encodeError("INVALID_ACCOUNT", error));
            return false;
        }
        utilisateur = new Utilisateur(0, request.name().strip(), email, request.phone(),
                request.password(), StatutUtilisateur.DECONNECTE);
        try {
            utilisateurDAO.ajouter(utilisateur);
            utilisateur.setMotdepasse(null);
            return true;
        } catch (SQLException e) {
            if (utilisateurDAO.rechercherParEmail(email) != null) {
                sendMessage(AuthenticationProtocol.encodeError("DUPLICATE_EMAIL",
                        "Cette adresse e-mail est déjà utilisée."));
            } else if (utilisateurDAO.rechercherParTelephone(request.phone()) != null) {
                sendMessage(AuthenticationProtocol.encodeError("DUPLICATE_PHONE",
                        "Ce numéro est déjà utilisé."));
            } else {
                sendMessage(AuthenticationProtocol.encodeError("SERVER_ERROR",
                        "Impossible de créer le compte."));
            }
            return false;
        }
    }

    private void handleStructuredSend(String command) {
        String requestId = extractRequestId(command);
        ChatProtocol.SendRequest request;
        try {
            request = ChatProtocol.decodeSendRequest(command);
        } catch (IOException e) {
            sendChatError(requestId, "MALFORMED_REQUEST", "Invalid send request.");
            return;
        }
        processPrivateMessage(
                request.requestId(), request.recipientId(), request.content(), false);
    }

    private void handleJsonMessageRequest(String command) {
        String requestId = extractJsonRequestId(command);
        try {
            ChatProtocol.JsonSendRequest request = ChatProtocol.decodeJsonSendRequest(command);
            processPrivateMessage(
                    request.requestId(), request.recipientId(), request.content(), true);
        } catch (IOException e) {
            sendJsonMessageError(requestId, "MALFORMED_REQUEST", "Invalid send request.");
        }
    }

    // The socket reader owns one bounded upload. Nothing is persisted until FILE_SEND.
    private String uploadId;
    private int uploadSize;
    private ByteArrayOutputStream upload;

    private void handleFile(String command) {
        String[] p = command.split("[|]", 5);
        if (p.length < 3 || !p[1].matches("[a-zA-Z0-9-]{1,64}")) return;
        String id = p[1];
        try {
            switch (p[0]) {
                case "FILE_GET" -> {
                    byte[] bytes = new FichierDAOImpl().download(Integer.parseInt(p[2]), userId);
                    for (int offset = 0; offset < bytes.length; offset += Attachment.CHUNK) {
                        if (!sendMessage("FILE_DATA|" + id + "|" + Attachment.chunk(bytes, offset))) return;
                    }
                    sendMessage("FILE_DONE|" + id);
                }
                case "FILE_BEGIN" -> {
                    int size = Integer.parseInt(p[2]);
                    if (size < 0 || size > Attachment.MAX_BYTES) throw new IllegalArgumentException();
                    uploadSize = size;
                    uploadId = id;
                    upload = new ByteArrayOutputStream();
                }
                case "FILE_PART" -> {
                    if (!id.equals(uploadId)) throw new IllegalArgumentException();
                    Attachment.append(upload, p[2], uploadSize);
                }
                case "FILE_SEND" -> {
                    if (!id.equals(uploadId) || p.length != 5) throw new IllegalArgumentException();
                    int target = Integer.parseInt(p[3]);
                    Attachment file = Attachment.parse(p[4]);
                    if (target <= 0 || file == null || file.size() != uploadSize || uploadSize != upload.size()) {
                        throw new IllegalArgumentException();
                    }
                    byte[] bytes = upload.toByteArray();
                    upload = null;
                    uploadId = null;
                    if (p[2].equals("group")) {
                        handleGroupChat(new DataProtocol.GroupChat(id, target, p[4]), bytes);
                    } else if (p[2].equals("private")) {
                        processPrivateMessage(id, target, p[4], true, bytes);
                    } else throw new IllegalArgumentException();
                }
                default -> throw new IllegalArgumentException();
            }
        } catch (SQLException | IllegalArgumentException failure) {
            if (id.equals(uploadId)) {
                uploadId = null;
                upload = null;
            }
            sendMessage("FILE_ERROR|" + id);
        }
    }

    private void processPrivateMessage(
            String requestId,
            int recipientId,
            String content,
            boolean jsonProtocol) {
        processPrivateMessage(requestId, recipientId, content, jsonProtocol, null);
    }

    private void processPrivateMessage(String requestId, int recipientId, String content,
            boolean jsonProtocol, byte[] file) {
        if (file == null && Attachment.parse(content) != null) {
            sendMessageError(requestId, "INVALID_FILE", "Missing file data.", jsonProtocol);
            return;
        }
        if (recipientId == userId) {
            sendMessageError(requestId, "INVALID_RECIPIENT",
                    "You cannot message yourself.", jsonProtocol);
            return;
        }

        try {
            if (utilisateurDAO.rechercherContactExcluant(userId, recipientId) == null) {
                sendMessageError(requestId, "INVALID_RECIPIENT",
                        "The selected recipient does not exist.", jsonProtocol);
                return;
            }
        } catch (SQLException e) {
            System.err.println("Could not validate recipient for user ID " + userId + ": "
                    + e.getMessage());
            sendMessageError(requestId, "RECIPIENT_UNAVAILABLE",
                    "The recipient could not be validated.", jsonProtocol);
            return;
        }

        ChatMessageInfo message;
        try {
            message = messageDAO.enregistrerMessagePrive(
                    userId, recipientId, requestId, content, file);
        } catch (SQLException e) {
            System.err.println("Could not persist a message from user ID " + userId + ": "
                    + e.getMessage());
            sendMessageError(requestId, "MESSAGE_NOT_SAVED",
                    "The message could not be saved.", jsonProtocol);
            return;
        }

        if (message.deliveryStatus() != MessageDeliveryStatus.DELIVERED) {
            DeliveryResult delivery = deliverMessage(message);
            if (delivery.statusPersisted()) {
                message = message.withDeliveryStatus(MessageDeliveryStatus.DELIVERED);
            } else {
                message = message.withDeliveryStatus(MessageDeliveryStatus.PERSISTED);
            }
        }
        sendMessage(jsonProtocol
                ? ChatProtocol.encodeJsonAck(requestId, message)
                : ChatProtocol.encodeAck(requestId, message));
    }

    private DeliveryResult deliverMessage(ChatMessageInfo message) {
        ClientHandler target = clientManager.getClient(message.recipientId());
        if (target == null) {
            return DeliveryResult.offline();
        }

        ChatMessageInfo delivered = message.withDeliveryStatus(MessageDeliveryStatus.DELIVERED);
        String payload;
        if (target.supportsJsonMessagingProtocol()) {
            payload = ChatProtocol.encodeJsonEvent(delivered);
        } else if (target.supportsStructuredProtocol()) {
            payload = ChatProtocol.encodeEvent(delivered);
        } else {
            payload = "[Message de " + message.senderName() + "] " + message.content();
        }
        if (!target.sendMessage(payload)) {
            return DeliveryResult.offline();
        }

        try {
            if (messageDAO.marquerCommeLivre(message.id(), message.recipientId())) {
                return DeliveryResult.delivered();
            }
            System.err.println("Could not update delivery status for message ID "
                    + message.id() + ": recipient update returned false.");
        } catch (SQLException e) {
            System.err.println("Could not update delivery status for message ID "
                    + message.id() + ": " + e.getMessage());
        }
        return DeliveryResult.socketOnly();
    }

    private void handleStructuredHistory(String command) {
        String requestId = extractRequestId(command);
        ChatProtocol.HistoryRequest request;
        try {
            request = ChatProtocol.decodeHistoryRequest(command);
        } catch (IOException e) {
            sendChatError(requestId, "MALFORMED_REQUEST", "Invalid history request.");
            return;
        }
        if (request.peerId() == userId) {
            sendChatError(request.requestId(), "INVALID_RECIPIENT",
                    "A conversation with yourself does not exist.");
            return;
        }
        try {
            List<ChatMessageInfo> messages = messageDAO.historiquePrivee(
                    userId,
                    request.peerId(),
                    request.limit());
            synchronized (this) {
                if (!sendMessage(ChatProtocol.encodeHistoryBegin(
                        request.requestId(), request.peerId()))) {
                    return;
                }
                for (ChatMessageInfo message : messages) {
                    if (!sendMessage(ChatProtocol.encodeHistoryItem(
                            request.requestId(), message))) {
                        return;
                    }
                }
                sendMessage(ChatProtocol.encodeHistoryEnd(request.requestId()));
            }
        } catch (SQLException e) {
            System.err.println("Could not load history for user ID " + userId + ": "
                    + e.getMessage());
            sendChatError(request.requestId(), "HISTORY_UNAVAILABLE",
                    "Conversation history could not be loaded.");
        }
    }

    // Serialize the initial snapshot and later updates for this socket, so a
    // concurrent change cannot be overwritten by an older snapshot.
    synchronized void refreshAvatar(int ownerId, boolean subscribe) {
        if (!jsonMessagingProtocol || (!subscribe && !watchedAvatars.contains(ownerId))) return;
        try {
            var visible = utilisateurDAO.visibleAvatar(userId, ownerId);
            if (visible.isPresent()) watchedAvatars.add(ownerId);
            else watchedAvatars.remove(ownerId);
            sendMessage(DataProtocol.avatarEvent(ownerId, visible.filter(s -> !s.isEmpty()).orElse(null)));
        } catch (SQLException e) {
            System.err.println("Unable to load avatar for user " + ownerId);
        }
    }

    private void handleDataRequest(String command) {
        DataProtocol.Request request;
        try {
            request = DataProtocol.decodeRequest(command);
        } catch (IOException e) {
            sendMessage(DataProtocol.encodeError(
                    extractJsonRequestId(command),
                    "MALFORMED_REQUEST",
                    "Invalid contacts or history request."));
            return;
        }

        if (request instanceof DataProtocol.WatchAvatar watch) {
            refreshAvatar(watch.userId(), true);
            return;
        }

        if (request instanceof DataProtocol.ProfileRequest profile) {
            try {
                // Only the authenticated socket determines the account.
                if (profile.update()) utilisateurDAO.updatePhoto(userId, profile.photo());
                sendMessage(DataProtocol.profileResponse(profile.requestId(), utilisateurDAO.profile(userId)));
                if (profile.update()) clientManager.publishAvatar(userId);
            } catch (SQLException e) {
                sendMessage(DataProtocol.encodeError(profile.requestId(), "PROFILE_UNAVAILABLE",
                        "Profile unavailable."));
            }
            return;
        }

        if (request instanceof DataProtocol.GroupChat chat) {
            handleGroupChat(chat, null);
            return;
        }

        if (request instanceof DataProtocol.ContactsRequest
                || request instanceof DataProtocol.SavedContacts) {
            var contactsRequest = request;
            try {
                List<ContactInfo> contacts = request instanceof DataProtocol.SavedContacts
                        ? utilisateurDAO.afficherContacts(userId)
                        : utilisateurDAO.afficherContactsExcluant(userId);
                synchronized (this) {
                    if (!sendMessage(DataProtocol.encodeContactsBegin(
                            contactsRequest.requestId()))) {
                        return;
                    }
                    for (ContactInfo contact : contacts) {
                        ContactInfo withStatus = new ContactInfo(
                                contact.id(),
                                contact.displayName(),
                                clientManager.isConnected(contact.id()));
                        if (!sendMessage(DataProtocol.encodeContact(
                                contactsRequest.requestId(), withStatus))) {
                            return;
                        }
                    }
                    sendMessage(DataProtocol.encodeContactsEnd(contactsRequest.requestId()));
                }
            } catch (SQLException e) {
                System.err.println("Unable to load contacts for user ID " + userId + ": "
                        + e.getMessage());
                sendMessage(DataProtocol.encodeError(
                        contactsRequest.requestId(),
                        "CONTACTS_UNAVAILABLE",
                        "Contacts could not be loaded."));
            }
            return;
        }

        if (request instanceof DataProtocol.AddContactRequest addContactRequest) {
            handleAddContactRequest(addContactRequest);
            return;
        }

        if (request instanceof DataProtocol.GroupsRequest groupsRequest) {
            handleGroupsRequest(groupsRequest);
            return;
        }

        if (request instanceof DataProtocol.GroupCreateRequest createGroupRequest) {
            handleGroupCreateRequest(createGroupRequest);
            return;
        }

        DataProtocol.HistoryRequest historyRequest = (DataProtocol.HistoryRequest) request;
        try {
            if (utilisateurDAO.rechercherContactExcluant(
                    userId, historyRequest.contactId()) == null) {
                sendMessage(DataProtocol.encodeError(
                        historyRequest.requestId(),
                        "INVALID_CONTACT",
                        "The selected contact does not exist."));
                return;
            }
            List<ChatMessageInfo> messages = messageDAO.historiquePrivee(
                    userId,
                    historyRequest.contactId(),
                    historyRequest.limit());
            synchronized (this) {
                if (!sendMessage(DataProtocol.encodeHistoryBegin(
                        historyRequest.requestId(), historyRequest.contactId()))) {
                    return;
                }
                for (ChatMessageInfo message : messages) {
                    if (!sendMessage(DataProtocol.encodeHistoryItem(
                            historyRequest.requestId(),
                            historyRequest.contactId(),
                            message))) {
                        return;
                    }
                }
                sendMessage(DataProtocol.encodeHistoryEnd(
                        historyRequest.requestId(), historyRequest.contactId()));
            }
        } catch (SQLException e) {
            System.err.println("Could not load history for user ID " + userId + ": "
                    + e.getMessage());
            sendMessage(DataProtocol.encodeError(
                    historyRequest.requestId(),
                    "HISTORY_UNAVAILABLE",
                    "Conversation history could not be loaded."));
        }
    }

    private void handleAddContactRequest(DataProtocol.AddContactRequest request) {
        try {
            ContactInfo contact = utilisateurDAO.rechercherContactExcluant(
                    userId, request.contactId());
            if (contact == null) {
                sendMessage(DataProtocol.encodeError(
                        request.requestId(),
                        "INVALID_CONTACT",
                        "The selected contact does not exist."));
                return;
            }
            if (utilisateurDAO.estContact(userId, request.contactId())) {
                sendMessage(DataProtocol.encodeError(
                        request.requestId(),
                        "ALREADY_CONTACT",
                        "The selected user is already a contact."));
                return;
            }
            if (!utilisateurDAO.addMutualContact(userId, request.contactId())) {
                sendMessage(DataProtocol.encodeError(
                        request.requestId(),
                        "ALREADY_CONTACT",
                        "The selected user is already a contact."));
                return;
            }
            notifyUser(request.contactId(), DataProtocol.encodeAddContactOk("event",
                    new ContactInfo(userId, username, true)));
            sendMessage(DataProtocol.encodeAddContactOk(
                    request.requestId(),
                    new ContactInfo(
                            contact.id(),
                            contact.displayName(),
                            clientManager.isConnected(contact.id()))));
        } catch (SQLException e) {
            System.err.println("Could not add contact for user ID " + userId + ": "
                    + e.getMessage());
            sendMessage(DataProtocol.encodeError(
                    request.requestId(),
                    "CONTACT_ADD_UNAVAILABLE",
                    "The contact could not be added."));
        }
    }

    private void handleGroupsRequest(DataProtocol.GroupsRequest request) {
        try {
            List<GroupInfo> groups = groupeDAO.afficherPourUtilisateur(userId).stream()
                    .map(this::withCurrentPresence)
                    .toList();
            // Keep each frame below the protocol limit even for large memberships.
            if (groups.isEmpty()) sendMessage(DataProtocol.encodeGroupsResponse(request.requestId(), groups));
            for (int i = 0; i < groups.size(); i++) {
                if (!sendMessage(DataProtocol.encodeGroupsResponse(request.requestId(),
                        List.of(groups.get(i)), i + 1 < groups.size()))) break;
            }
        } catch (SQLException | IllegalArgumentException e) {
            System.err.println("Could not load groups for user ID " + userId + ": "
                    + e.getMessage());
            sendMessage(DataProtocol.encodeError(
                    request.requestId(),
                    "GROUPS_UNAVAILABLE",
                    "Groups could not be loaded."));
        }
    }

    private void handleGroupCreateRequest(DataProtocol.GroupCreateRequest request) {
        Set<Integer> memberIds = Set.copyOf(request.memberIds());
        if (memberIds.contains(userId)) {
            sendMessage(DataProtocol.encodeError(
                    request.requestId(),
                    "INVALID_GROUP_MEMBER",
                    "You are added to each group automatically."));
            return;
        }
        try {
            for (int memberId : memberIds) {
                if (!utilisateurDAO.estContact(userId, memberId)) {
                    sendMessage(DataProtocol.encodeError(
                            request.requestId(),
                            "INVALID_GROUP_MEMBER",
                            "Every group member must be one of your contacts."));
                    return;
                }
            }
            GroupInfo group = groupeDAO.creerGroupe(userId, request.name(), memberIds);
            String event = DataProtocol.groupAdded(withCurrentPresence(group));
            memberIds.forEach(id -> notifyUser(id, event));
            sendMessage(DataProtocol.encodeGroupCreated(
                    request.requestId(), withCurrentPresence(group)));
        } catch (SQLException e) {
            System.err.println("Could not create a group for user ID " + userId + ": "
                    + e.getMessage());
            sendMessage(DataProtocol.encodeError(
                    request.requestId(),
                    "GROUP_CREATE_UNAVAILABLE",
                    "The group could not be created."));
        }
    }

    private void notifyUser(int id, String event) {
        ClientHandler peer = clientManager.getClient(id);
        if (peer != null && peer.supportsJsonMessagingProtocol()) peer.sendMessage(event);
    }

    private void handleGroupChat(DataProtocol.GroupChat chat, byte[] file) {
        if (file == null && chat.content() != null && Attachment.parse(chat.content()) != null) {
            sendMessage(DataProtocol.encodeError(chat.requestId(), "INVALID_FILE", "Missing file data."));
            return;
        }
        try {
            GroupInfo group = groupeDAO.rechercherInfos(chat.groupId());
            if (group == null || group.members().stream().noneMatch(m -> m.id() == userId)) {
                sendMessage(DataProtocol.encodeError(chat.requestId(), "NOT_GROUP_MEMBER",
                        "Group unavailable."));
                return;
            }
            if (chat.content() == null) {
                var history = groupeDAO.history(group.id(), userId);
                // Keep large voice notes in their own frame. Up to four ordinary
                // messages fit even with six-byte JSON escapes.
                for (int start = 0; start <= history.size();) {
                    int end = start;
                    while (end < history.size() && end < start + 4
                            && history.get(end).content().length() <= 4096) end++;
                    if (end == start && start < history.size()) end++;
                    boolean more = end < history.size();
                    if (!sendMessage(DataProtocol.groupMessages(chat.requestId(),
                            history.subList(start, end), more)) || !more) break;
                    start = end;
                }
                return;
            }
            var messages = List.of(groupeDAO.send(group.id(), userId, username, chat.content(), file));
            sendMessage(DataProtocol.groupMessages(chat.requestId(), messages));
            String event = DataProtocol.groupMessages("event", messages);
            for (ContactInfo member : group.members()) {
                if (member.id() != userId) notifyUser(member.id(), event);
            }
        } catch (SQLException e) {
            sendMessage(DataProtocol.encodeError(chat.requestId(), "GROUP_CHAT_UNAVAILABLE",
                    "Group chat unavailable."));
        }
    }

    private GroupInfo withCurrentPresence(GroupInfo group) {
        List<ContactInfo> members = group.members().stream()
                .map(member -> new ContactInfo(
                        member.id(),
                        member.displayName(),
                        clientManager.isConnected(member.id())))
                .collect(Collectors.toList());
        return new GroupInfo(group.id(), group.name(), members);
    }

    private void handleStructuredRead(String command) {
        String requestId = extractRequestId(command);
        ChatProtocol.ReadRequest request;
        try {
            request = ChatProtocol.decodeReadRequest(command);
        } catch (IOException e) {
            sendChatError(requestId, "MALFORMED_REQUEST", "Invalid read request.");
            return;
        }
        try {
            boolean markedRead = messageDAO.marquerCommeLu(request.messageId(), userId);
            sendMessage(ChatProtocol.encodeReadAck(
                    request.requestId(), request.messageId(), markedRead));
        } catch (SQLException e) {
            System.err.println("Could not mark message as read for user ID " + userId + ": "
                    + e.getMessage());
            sendChatError(request.requestId(), "READ_STATUS_UNAVAILABLE",
                    "The message read status could not be updated.");
        }
    }

    private void handleLegacySend(String command) {
        String[] parts = command.split(" ", 3);
        if (parts.length < 3 || parts[1].isBlank() || parts[2].isBlank()) {
            sendMessage("UTILISATION : /msg ID Bonjour");
            return;
        }

        int recipientId;
        try {
            recipientId = Integer.parseInt(parts[1]);
        } catch (NumberFormatException e) {
            sendMessage("ERREUR : L'ID du destinataire doit être un nombre.");
            return;
        }
        if (recipientId == userId) {
            sendMessage("ERREUR : Vous ne pouvez pas vous envoyer un message.");
            return;
        }

        try {
            ChatMessageInfo message = messageDAO.enregistrerMessagePrive(
                    userId,
                    recipientId,
                    UUID.randomUUID().toString(),
                    parts[2]);
            DeliveryResult delivery = message.deliveryStatus() == MessageDeliveryStatus.DELIVERED
                    ? DeliveryResult.delivered()
                    : deliverMessage(message);
            if (delivery.socketDelivered()) {
                sendMessage("Message envoyé à l'utilisateur ID " + recipientId);
            } else {
                sendMessage("Message enregistré. Le destinataire est déconnecté.");
            }
        } catch (SQLException e) {
            System.err.println("Could not persist a legacy message from user ID " + userId + ": "
                    + e.getMessage());
            sendMessage("ERREUR : Impossible d'enregistrer le message.");
        }
    }

    private void sendUnreadMessages() {
        List<Message> messagesNonLus = messageDAO.afficherMessagesNonLus(userId);
        if (messagesNonLus.isEmpty()) {
            sendMessage("Vous n'avez aucun message non lu.");
            return;
        }
        sendMessage("===== MESSAGES NON LUS =====");
        for (Message message : messagesNonLus) {
            String date = message.getDateEnvoi().format(LEGACY_DATE_FORMAT);
            sendMessage("[" + date + "] " + message.getExpediteur().getNom()
                    + " : " + message.getContenu());
        }
        sendMessage("===== FIN DES MESSAGES NON LUS =====");
    }

    private void sendLegacyHistory(String command) {
        String[] parts = command.split(" ", 2);
        if (parts.length < 2 || parts[1].isBlank()) {
            sendMessage("UTILISATION : /history ID");
            return;
        }

        int recipientId;
        try {
            recipientId = Integer.parseInt(parts[1].trim());
        } catch (NumberFormatException e) {
            sendMessage("ERREUR : L'ID doit être un nombre.");
            return;
        }
        if (recipientId == userId) {
            sendMessage("Aucune conversation trouvée.");
            return;
        }

        try {
            List<ChatMessageInfo> history =
                    messageDAO.historiquePrivee(userId, recipientId, 500);
            if (history.isEmpty()) {
                sendMessage("Aucune conversation trouvée.");
                return;
            }
            sendMessage("===== HISTORIQUE =====");
            for (ChatMessageInfo message : history) {
                String date = message.sentAt().format(LEGACY_DATE_FORMAT);
                sendMessage("[" + date + "] " + message.senderName()
                        + " : " + message.content());
            }
            sendMessage("===== FIN HISTORIQUE =====");
        } catch (SQLException e) {
            System.err.println("Could not load legacy history for user ID " + userId + ": "
                    + e.getMessage());
            sendMessage("ERREUR : Impossible de charger l'historique.");
        }
    }

    private void sendContacts() {
        synchronized (this) {
            if (!sendMessage(ContactProtocol.BEGIN_MARKER)) {
                return;
            }
            try {
                for (ContactInfo contact : utilisateurDAO.afficherContactsExcluant(userId)) {
                    ContactInfo withStatus = new ContactInfo(
                            contact.id(),
                            contact.displayName(),
                            clientManager.isConnected(contact.id()));
                    if (!sendMessage(ContactProtocol.encode(withStatus))) {
                        return;
                    }
                }
            } catch (SQLException e) {
                System.err.println("Unable to load contacts for user ID " + userId + ": "
                        + e.getMessage());
                sendMessage(ContactProtocol.ERROR_MARKER);
            }
            sendMessage(ContactProtocol.END_MARKER);
        }
    }

    private void sendChatError(String requestId, String code, String message) {
        sendMessage(ChatProtocol.encodeError(requestId, code, message));
    }

    private void sendJsonMessageError(String requestId, String code, String message) {
        sendMessage(ChatProtocol.encodeJsonError(requestId, code, message));
    }

    private void sendMessageError(
            String requestId,
            String code,
            String message,
            boolean jsonProtocol) {
        if (jsonProtocol) {
            sendJsonMessageError(requestId, code, message);
        } else {
            sendChatError(requestId, code, message);
        }
    }

    private void sendAuthenticationFailure(
            boolean structuredAuthentication,
            String code,
            String message) {
        if (structuredAuthentication) {
            sendMessage(AuthenticationProtocol.encodeError(code, message));
        } else {
            sendMessage("ERREUR : " + message);
        }
    }

    private static String extractRequestId(String command) {
        String[] parts = command.split("\\|", -1);
        if (parts.length > 1 && parts[1].matches("[A-Za-z0-9-]{1,64}")) {
            return parts[1];
        }
        return UUID.randomUUID().toString();
    }

    private static String extractJsonRequestId(String command) {
        try {
            String value = new com.fasterxml.jackson.databind.ObjectMapper()
                    .readTree(command)
                    .path("requestId")
                    .asText();
            return value.matches("[A-Za-z0-9-]{1,64}") ? value : UUID.randomUUID().toString();
        } catch (IOException | RuntimeException e) {
            return UUID.randomUUID().toString();
        }
    }

    private record DeliveryResult(boolean socketDelivered, boolean statusPersisted) {
        private static DeliveryResult offline() {
            return new DeliveryResult(false, false);
        }

        private static DeliveryResult socketOnly() {
            return new DeliveryResult(true, false);
        }

        private static DeliveryResult delivered() {
            return new DeliveryResult(true, true);
        }
    }

    private void disconnect() {
        closeCalls();
        boolean wasRegistered = registered;
        registered = false;
        if (wasRegistered) {
            boolean removed = clientManager.removeClient(userId, this, () -> {
                try {
                    utilisateurDAO.modifierStatut(userId, StatutUtilisateur.DECONNECTE);
                } catch (SQLException e) {
                    System.err.println("Could not mark user " + userId
                            + " disconnected: " + e.getMessage());
                }
                clientManager.publishPresence(userId, this, false);
            });
            if (removed) {
                clientManager.broadcastToReadyClients(
                        "[INFO] " + username + " a quitté le serveur.",
                        null);
            }
        }
        try {
            if (!clientSocket.isClosed()) {
                clientSocket.close();
            }
        } catch (IOException e) {
            System.err.println("Could not close the client socket: " + e.getMessage());
        }
    }

    private static final class UserStatusUpdateException extends RuntimeException {
        private UserStatusUpdateException(SQLException cause) {
            super(cause);
        }
    }
}
