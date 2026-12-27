package com.whatsapp.protocol;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.whatsapp.model.ChatMessageInfo;
import com.whatsapp.model.ContactInfo;
import com.whatsapp.model.UserProfile;
import com.whatsapp.model.GroupInfo;
import com.whatsapp.model.MessageDeliveryStatus;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** JSON request and response frames for authenticated contacts and history operations. */
public final class DataProtocol {

    public static final int DEFAULT_HISTORY_LIMIT = 500;
    public static final int MAX_FRAME_BYTES = 128 * 1024;
    private static final ObjectMapper JSON = new ObjectMapper();

    private DataProtocol() {
    }

    public static String encodeContactsRequest(String requestId) {
        ObjectNode frame = baseRequest("CONTACTS_REQUEST", requestId);
        return write(frame);
    }

    public static String encodeAddContactRequest(String requestId, int contactId) {
        requirePositive(contactId, "contact ID");
        ObjectNode frame = baseRequest("ADD_CONTACT_REQUEST", requestId);
        frame.put("contactId", contactId);
        return write(frame);
    }

    public static String encodeHistoryRequest(String requestId, int contactId, int limit) {
        requirePositive(contactId, "contact ID");
        if (limit < 1 || limit > DEFAULT_HISTORY_LIMIT) {
            throw new IllegalArgumentException("History limit is outside the supported range.");
        }
        ObjectNode frame = baseRequest("HISTORY_REQUEST", requestId);
        frame.put("contactId", contactId);
        frame.put("limit", limit);
        return write(frame);
    }

    public static String watchAvatar(int userId) {
        requirePositive(userId, "user ID");
        return write(baseRequest("AVATAR_WATCH", "event").put("userId", userId));
    }

    public static String avatarEvent(int userId, String photo) {
        return write(baseResponse("AVATAR", "event").put("userId", userId).put("photo", photo));
    }

    public static String profileRequest(String id) {
        return write(baseRequest("PROFILE_GET", id));
    }

    public static String photoRequest(String id, String photo) {
        if (photo == null) return write(baseRequest("PHOTO_REMOVE", id));
        if (!UserProfile.validPhoto(photo)) throw new IllegalArgumentException("Invalid photo");
        return write(baseRequest("PHOTO_SET", id).put("photo", photo));
    }

    public static String profileResponse(String id, UserProfile profile) {
        return write(baseResponse("PROFILE", id).set("profile", JSON.valueToTree(profile)));
    }

    public static String encodeSavedContacts(String id) {
        return write(baseRequest("SAVED_CONTACTS", id));
    }

    public static boolean validGroupContent(String text) {
        return text != null && ((text.length() <= 4096 && !text.isBlank())
                || com.whatsapp.media.VoiceNote.valid(text));
    }

    public static String groupChat(String id, int groupId, String text) {
        var frame = baseRequest(text == null ? "GROUP_HISTORY" : "GROUP_SEND", id);
        frame.put("groupId", groupId);
        if (text != null) frame.put("content", text);
        return write(frame);
    }

    public static String groupMessages(String id, List<GroupMessage> messages) {
        return groupMessages(id, messages, false);
    }

    public static String groupMessages(String id, List<GroupMessage> messages, boolean more) {
        return write(baseResponse("GROUP_MESSAGES", id).put("more", more)
                .set("messages", JSON.valueToTree(messages)));
    }

    public static String groupAdded(GroupInfo group) {
        return write(baseResponse("GROUP_ADDED", "event").set("group", encodeGroupNode(group)));
    }

    public static String encodeGroupsRequest(String requestId) {
        return write(baseRequest("GROUPS_REQUEST", requestId));
    }

    public static String encodeGroupCreateRequest(
            String requestId,
            String name,
            List<Integer> memberIds) {
        validateGroupName(name);
        validateGroupMemberIds(memberIds);
        ObjectNode frame = baseRequest("GROUP_CREATE_REQUEST", requestId);
        frame.put("nameBase64", encodeText(name.trim()));
        frame.set("memberIds", JSON.valueToTree(memberIds));
        return write(frame);
    }

    public static Request decodeRequest(String line) throws IOException {
        JsonNode frame = parseObject(line);
        String type = requiredText(frame, "type");
        String requestId = requiredRequestId(frame);
        return switch (type) {
            case "CONTACTS_REQUEST" -> new ContactsRequest(requestId);
            case "ADD_CONTACT_REQUEST" -> new AddContactRequest(
                    requestId, requiredPositiveInt(frame, "contactId"));
            case "HISTORY_REQUEST" -> {
                int contactId = requiredPositiveInt(frame, "contactId");
                int limit = requiredPositiveInt(frame, "limit");
                if (limit > DEFAULT_HISTORY_LIMIT) {
                    throw new IOException("History limit is outside the supported range.");
                }
                yield new HistoryRequest(requestId, contactId, limit);
            }
            case "AVATAR_WATCH" -> new WatchAvatar(requestId, requiredPositiveInt(frame, "userId"));
            case "PROFILE_GET" -> new ProfileRequest(requestId, false, null);
            case "PHOTO_REMOVE" -> new ProfileRequest(requestId, true, null);
            case "PHOTO_SET" -> {
                String photo = requiredText(frame, "photo");
                if (!UserProfile.validPhoto(photo)) throw new IOException("Invalid photo");
                yield new ProfileRequest(requestId, true, photo);
            }
            case "SAVED_CONTACTS" -> new SavedContacts(requestId);
            case "GROUP_SEND", "GROUP_HISTORY" -> {
                String text = type.equals("GROUP_SEND") ? requiredText(frame, "content") : null;
                if (text != null && !validGroupContent(text)) {
                    throw new IOException("Invalid group message.");
                }
                yield new GroupChat(requestId, requiredPositiveInt(frame, "groupId"), text);
            }
            case "GROUPS_REQUEST" -> new GroupsRequest(requestId);
            case "GROUP_CREATE_REQUEST" -> {
                String name = decodeText(requiredText(frame, "nameBase64"));
                if (name.isBlank() || name.trim().length() > 100) {
                    throw new IOException("Invalid group name.");
                }
                yield new GroupCreateRequest(requestId, name.trim(), decodeMemberIds(frame));
            }
            default -> throw new IOException("Unknown data request type.");
        };
    }

    public static String encodeContactsBegin(String requestId) {
        return write(baseResponse("CONTACTS_BEGIN", requestId));
    }

    public static String encodeContact(String requestId, ContactInfo contact) {
        ObjectNode frame = baseResponse("CONTACT_ITEM", requestId);
        frame.put("id", contact.id());
        frame.put("displayNameBase64", encodeText(contact.displayName()));
        frame.put("online", contact.online());
        return write(frame);
    }

    public static String encodeContactsEnd(String requestId) {
        return write(baseResponse("CONTACTS_END", requestId));
    }

    public static String encodeAddContactOk(String requestId, ContactInfo contact) {
        ObjectNode frame = baseResponse("ADD_CONTACT_OK", requestId);
        frame.put("id", contact.id());
        frame.put("displayNameBase64", encodeText(contact.displayName()));
        frame.put("online", contact.online());
        return write(frame);
    }

    public static String encodeHistoryBegin(String requestId, int contactId) {
        requirePositive(contactId, "contact ID");
        ObjectNode frame = baseResponse("HISTORY_BEGIN", requestId);
        frame.put("contactId", contactId);
        return write(frame);
    }

    public static String encodeHistoryItem(
            String requestId,
            int contactId,
            ChatMessageInfo message) {
        requirePositive(contactId, "contact ID");
        ObjectNode frame = baseResponse("HISTORY_ITEM", requestId);
        frame.put("contactId", contactId);
        frame.put("id", message.id());
        frame.put("senderId", message.senderId());
        frame.put("recipientId", message.recipientId());
        frame.put("senderName", encodeText(message.senderName()));
        frame.put("contentBase64", encodeText(message.content()));
        frame.put("sentAt", message.sentAt().toString());
        frame.put("read", message.read());
        frame.put("deliveryStatus", message.deliveryStatus().name());
        return write(frame);
    }

    public static String encodeHistoryEnd(String requestId, int contactId) {
        requirePositive(contactId, "contact ID");
        ObjectNode frame = baseResponse("HISTORY_END", requestId);
        frame.put("contactId", contactId);
        return write(frame);
    }

    public static String encodeError(String requestId, String code, String message) {
        validateRequestId(requestId);
        if (code == null || !code.matches("[A-Z_]{1,32}") || message == null) {
            throw new IllegalArgumentException("Invalid data error.");
        }
        ObjectNode frame = baseResponse("DATA_ERROR", requestId);
        frame.put("code", code);
        frame.put("message", message);
        return write(frame);
    }

    public static String encodeGroupsResponse(String requestId, List<GroupInfo> groups) {
        return encodeGroupsResponse(requestId, groups, false);
    }

    public static String encodeGroupsResponse(String requestId, List<GroupInfo> groups, boolean more) {
        ObjectNode frame = baseResponse("GROUPS_RESPONSE", requestId);
        if (more) frame.put("more", true);
        frame.set("groups", JSON.valueToTree(groups.stream()
                .map(DataProtocol::encodeGroupNode)
                .toList()));
        return write(frame);
    }

    public static String encodeGroupCreated(String requestId, GroupInfo group) {
        ObjectNode frame = baseResponse("GROUP_CREATE_OK", requestId);
        frame.set("group", encodeGroupNode(group));
        return write(frame);
    }

    public static Response decodeResponse(String line) throws IOException {
        JsonNode frame = parseObject(line);
        String type = requiredText(frame, "type");
        String requestId = requiredRequestId(frame);
        return switch (type) {
            case "CONTACTS_BEGIN" -> new ContactsBegin(requestId);
            case "CONTACT_ITEM" -> {
                int id = requiredPositiveInt(frame, "id");
                String name = decodeText(requiredText(frame, "displayNameBase64"));
                JsonNode online = frame.get("online");
                if (name.isBlank() || online == null || !online.isBoolean()) {
                    throw new IOException("Malformed contact record.");
                }
                yield new ContactItemResponse(
                        requestId, new ContactInfo(id, name, online.booleanValue()));
            }
            case "CONTACTS_END" -> new ContactsEnd(requestId);
            case "ADD_CONTACT_OK" -> {
                int id = requiredPositiveInt(frame, "id");
                String name = decodeText(requiredText(frame, "displayNameBase64"));
                JsonNode online = frame.get("online");
                if (name.isBlank() || online == null || !online.isBoolean()) {
                    throw new IOException("Malformed added contact record.");
                }
                yield new AddContactOk(
                        requestId, new ContactInfo(id, name, online.booleanValue()));
            }
            case "HISTORY_BEGIN" -> new HistoryBegin(
                    requestId, requiredPositiveInt(frame, "contactId"));
            case "HISTORY_ITEM" -> new HistoryItemResponse(
                    requestId,
                    requiredPositiveInt(frame, "contactId"),
                    decodeHistoryMessage(frame));
            case "HISTORY_END" -> new HistoryEnd(
                    requestId, requiredPositiveInt(frame, "contactId"));
            case "AVATAR" -> {
                String photo = frame.hasNonNull("photo") ? requiredText(frame, "photo") : null;
                if (photo != null && !UserProfile.validPhoto(photo)) throw new IOException("Invalid avatar");
                yield new AvatarEvent(requestId, requiredPositiveInt(frame, "userId"), photo);
            }
            case "PROFILE" -> {
                UserProfile profile = JSON.treeToValue(frame.path("profile"), UserProfile.class);
                if (profile == null || profile.id() <= 0 || profile.name() == null
                        || (profile.photo() != null && !UserProfile.validPhoto(profile.photo()))) {
                    throw new IOException("Invalid profile");
                }
                yield new ProfileResponse(requestId, profile);
            }
            case "GROUP_ADDED" -> new GroupAdded(requestId, decodeGroup(frame.get("group")));
            case "GROUP_MESSAGES" -> new GroupMessages(requestId, List.of(
                    JSON.treeToValue(frame.get("messages"), GroupMessage[].class)), frame.path("more").asBoolean());
            case "GROUPS_RESPONSE" -> new GroupsResponse(
                    requestId, decodeGroups(frame), frame.path("more").asBoolean());
            case "GROUP_CREATE_OK" -> new GroupCreated(
                    requestId, decodeGroup(frame.get("group")));
            case "DATA_ERROR" -> {
                String code = requiredText(frame, "code");
                String message = requiredText(frame, "message");
                if (!code.matches("[A-Z_]{1,32}")) {
                    throw new IOException("Malformed data error code.");
                }
                yield new ErrorResponse(requestId, code, message);
            }
            default -> throw new IOException("Unknown data response type.");
        };
    }

    private static HistoryMessage decodeHistoryMessage(JsonNode frame) throws IOException {
        int id = requiredPositiveInt(frame, "id");
        int senderId = requiredPositiveInt(frame, "senderId");
        int recipientId = requiredPositiveInt(frame, "recipientId");
        String senderName = decodeText(requiredText(frame, "senderName"));
        String content = decodeText(requiredText(frame, "contentBase64"));
        String sentAtValue = requiredText(frame, "sentAt");
        LocalDateTime sentAt;
        try {
            sentAt = LocalDateTime.parse(sentAtValue);
        } catch (RuntimeException e) {
            throw new IOException("Malformed message timestamp.", e);
        }

        JsonNode read = frame.get("read");
        String delivery = requiredText(frame, "deliveryStatus");
        if (senderName.isBlank() || read == null || !read.isBoolean()) {
            throw new IOException("Malformed history message.");
        }
        MessageDeliveryStatus status;
        try {
            status = MessageDeliveryStatus.valueOf(delivery);
        } catch (IllegalArgumentException e) {
            throw new IOException("Malformed delivery status.", e);
        }
        return new HistoryMessage(
                id,
                senderId,
                recipientId,
                senderName,
                content,
                sentAt,
                read.booleanValue(),
                status);
    }

    private static ObjectNode encodeGroupNode(GroupInfo group) {
        ObjectNode node = JSON.createObjectNode();
        node.put("id", group.id());
        node.put("nameBase64", encodeText(group.name()));
        var members = node.putArray("members");
        for (ContactInfo member : group.members()) {
            ObjectNode memberNode = members.addObject();
            memberNode.put("id", member.id());
            memberNode.put("displayNameBase64", encodeText(member.displayName()));
            memberNode.put("online", member.online());
        }
        return node;
    }

    private static List<GroupInfo> decodeGroups(JsonNode frame) throws IOException {
        JsonNode groupsNode = frame.get("groups");
        if (groupsNode == null || !groupsNode.isArray()) {
            throw new IOException("Malformed groups response.");
        }
        List<GroupInfo> groups = new ArrayList<>();
        Set<Integer> groupIds = new HashSet<>();
        for (JsonNode groupNode : groupsNode) {
            GroupInfo group = decodeGroup(groupNode);
            if (!groupIds.add(group.id())) {
                throw new IOException("Duplicate group ID.");
            }
            groups.add(group);
        }
        return List.copyOf(groups);
    }

    private static GroupInfo decodeGroup(JsonNode node) throws IOException {
        if (node == null || !node.isObject()) {
            throw new IOException("Malformed group record.");
        }
        int groupId = requiredPositiveInt(node, "id");
        String name = decodeText(requiredText(node, "nameBase64"));
        JsonNode membersNode = node.get("members");
        if (name.isBlank() || membersNode == null || !membersNode.isArray()
                || membersNode.isEmpty() || membersNode.size() > 257) {
            throw new IOException("Malformed group record.");
        }
        List<ContactInfo> members = new ArrayList<>();
        Set<Integer> memberIds = new HashSet<>();
        for (JsonNode member : membersNode) {
            int id = requiredPositiveInt(member, "id");
            String displayName = decodeText(requiredText(member, "displayNameBase64"));
            JsonNode online = member.get("online");
            if (displayName.isBlank() || online == null || !online.isBoolean()
                    || !memberIds.add(id)) {
                throw new IOException("Malformed or duplicate group member.");
            }
            members.add(new ContactInfo(id, displayName, online.booleanValue()));
        }
        return new GroupInfo(groupId, name, members);
    }

    private static List<Integer> decodeMemberIds(JsonNode frame) throws IOException {
        JsonNode ids = frame.get("memberIds");
        if (ids == null || !ids.isArray() || ids.isEmpty() || ids.size() > 256) {
            throw new IOException("Invalid group member list.");
        }
        List<Integer> result = new ArrayList<>();
        Set<Integer> unique = new HashSet<>();
        for (JsonNode id : ids) {
            if (!id.isIntegralNumber() || id.longValue() <= 0
                    || id.longValue() > Integer.MAX_VALUE || !unique.add(id.intValue())) {
                throw new IOException("Invalid or duplicate group member ID.");
            }
            result.add(id.intValue());
        }
        return List.copyOf(result);
    }

    private static void validateGroupName(String name) {
        if (name == null || name.isBlank() || name.trim().length() > 100) {
            throw new IllegalArgumentException("Group name must contain 1 to 100 characters.");
        }
    }

    private static void validateGroupMemberIds(List<Integer> memberIds) {
        if (memberIds == null || memberIds.isEmpty() || memberIds.size() > 256
                || memberIds.stream().anyMatch(id -> id == null || id <= 0)
                || new HashSet<>(memberIds).size() != memberIds.size()) {
            throw new IllegalArgumentException("Invalid group member list.");
        }
    }

    public static boolean isJsonFrame(String line) {
        return line != null && line.stripLeading().startsWith("{");
    }

    private static ObjectNode baseRequest(String type, String requestId) {
        validateRequestId(requestId);
        ObjectNode frame = JSON.createObjectNode();
        frame.put("type", type);
        frame.put("requestId", requestId);
        return frame;
    }

    private static ObjectNode baseResponse(String type, String requestId) {
        return baseRequest(type, requestId);
    }

    private static ObjectNode parseObject(String line) throws IOException {
        if (line == null || line.isBlank()
                || line.getBytes(StandardCharsets.UTF_8).length > MAX_FRAME_BYTES) {
            throw new IOException("Malformed or oversized data frame.");
        }
        JsonNode frame;
        try {
            frame = JSON.readTree(line);
        } catch (IOException e) {
            throw new IOException("Malformed JSON data frame.", e);
        }
        if (frame == null || !frame.isObject()) {
            throw new IOException("Data frame must be a JSON object.");
        }
        return (ObjectNode) frame;
    }

    private static String requiredText(JsonNode frame, String name) throws IOException {
        JsonNode value = frame.get(name);
        if (value == null || !value.isTextual()) {
            throw new IOException("Missing or malformed " + name + ".");
        }
        return value.textValue();
    }

    private static String requiredRequestId(JsonNode frame) throws IOException {
        String requestId = requiredText(frame, "requestId");
        if (!requestId.matches("[A-Za-z0-9-]{1,64}")) {
            throw new IOException("Malformed request ID.");
        }
        return requestId;
    }

    private static int requiredPositiveInt(JsonNode frame, String name) throws IOException {
        JsonNode value = frame.get(name);
        if (value == null || !value.isIntegralNumber()
                || value.longValue() <= 0 || value.longValue() > Integer.MAX_VALUE) {
            throw new IOException("Missing or malformed " + name + ".");
        }
        return value.intValue();
    }

    private static void validateRequestId(String requestId) {
        if (requestId == null || !requestId.matches("[A-Za-z0-9-]{1,64}")) {
            throw new IllegalArgumentException("Invalid request ID.");
        }
    }

    private static void requirePositive(int value, String name) {
        if (value <= 0) {
            throw new IllegalArgumentException(name + " must be positive.");
        }
    }

    private static String write(ObjectNode frame) {
        try {
            String line = JSON.writeValueAsString(frame);
            if (line.getBytes(StandardCharsets.UTF_8).length > MAX_FRAME_BYTES) {
                throw new IllegalArgumentException("Data frame exceeds the supported size.");
            }
            return line;
        } catch (IOException e) {
            throw new IllegalArgumentException("Could not encode data frame.", e);
        }
    }

    private static String encodeText(String value) {
        return Base64.getEncoder().encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    private static String decodeText(String value) throws IOException {
        try {
            byte[] bytes = Base64.getDecoder().decode(value);
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (IllegalArgumentException | CharacterCodingException e) {
            throw new IOException("Malformed encoded text.", e);
        }
    }

    public sealed interface Request permits ContactsRequest, AddContactRequest, HistoryRequest,
            GroupsRequest, GroupCreateRequest, SavedContacts, GroupChat, ProfileRequest, WatchAvatar {
        String requestId();
    }

    public record WatchAvatar(String requestId, int userId) implements Request {}
    public record AvatarEvent(String requestId, int userId, String photo) implements Response {}

    public record ProfileRequest(String requestId, boolean update, String photo) implements Request {}
    public record ProfileResponse(String requestId, UserProfile profile) implements Response {}

    public record SavedContacts(String requestId) implements Request {}
    public record GroupChat(String requestId, int groupId, String content) implements Request {}
    public record GroupMessage(int groupId, int id, int senderId, String sender,
                               String content, String sentAt) {}

    public record ContactsRequest(String requestId) implements Request {
    }

    public record AddContactRequest(String requestId, int contactId) implements Request {
    }

    public record HistoryRequest(String requestId, int contactId, int limit) implements Request {
    }

    public record GroupsRequest(String requestId) implements Request {
    }

    public record GroupCreateRequest(
            String requestId,
            String name,
            List<Integer> memberIds) implements Request {
        public GroupCreateRequest {
            memberIds = List.copyOf(memberIds);
        }
    }

    public sealed interface Response permits ContactsBegin, ContactItemResponse, ContactsEnd,
            AddContactOk, HistoryBegin, HistoryItemResponse, HistoryEnd,
            GroupsResponse, GroupCreated, GroupAdded, GroupMessages, ProfileResponse, AvatarEvent, ErrorResponse {
        String requestId();
    }

    public record ContactsBegin(String requestId) implements Response {
    }

    public record ContactItemResponse(String requestId, ContactInfo contact) implements Response {
    }

    public record ContactsEnd(String requestId) implements Response {
    }

    public record AddContactOk(String requestId, ContactInfo contact) implements Response {
    }

    public record HistoryBegin(String requestId, int contactId) implements Response {
    }

    public record HistoryItemResponse(
            String requestId,
            int contactId,
            HistoryMessage message) implements Response {
    }

    public record HistoryEnd(String requestId, int contactId) implements Response {
    }

    public record GroupAdded(String requestId, GroupInfo group) implements Response {}
    public record GroupMessages(String requestId, List<GroupMessage> messages, boolean more) implements Response {}

    public record GroupsResponse(String requestId, List<GroupInfo> groups, boolean more) implements Response {
        public GroupsResponse {
            groups = List.copyOf(groups);
        }
    }

    public record GroupCreated(String requestId, GroupInfo group) implements Response {
    }

    public record HistoryMessage(
            int id,
            int senderId,
            int recipientId,
            String senderName,
            String content,
            LocalDateTime sentAt,
            boolean read,
            MessageDeliveryStatus deliveryStatus) {
    }

    public record ErrorResponse(String requestId, String code, String message)
            implements Response {
    }
}
