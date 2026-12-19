package com.whatsapp.protocol;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.whatsapp.model.ChatMessageInfo;
import com.whatsapp.model.MessageDeliveryStatus;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Base64;

/** Framing and validation for the additive JavaFX messaging protocol. */
public final class ChatProtocol {

    public static final String HELLO = "CHAT_HELLO|1";
    public static final String READY = "CHAT_READY|1";
    public static final String JSON_HELLO =
            "{\"type\":\"CHAT_PROTOCOL_HELLO\",\"version\":1}";
    public static final String JSON_READY =
            "{\"type\":\"CHAT_PROTOCOL_READY\",\"version\":1}";
    public static final int MAX_MESSAGE_BYTES = 64 * 1024;
    private static final int MAX_FRAME_BYTES = 128 * 1024;
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String SEND = "CHAT_SEND";
    private static final String HISTORY = "CHAT_HISTORY";
    private static final String READ = "CHAT_READ";

    private ChatProtocol() {
    }

    public static String encodeSendRequest(String requestId, int recipientId, String content) {
        validateRequestId(requestId);
        validateUserId(recipientId);
        validateContent(content);
        if (content.isBlank()) {
            throw new IllegalArgumentException("Message content must not be blank.");
        }
        return SEND + "|" + requestId + "|" + recipientId + "|" + encodeText(content);
    }

    public static String encodeJsonSendRequest(
            String requestId,
            int recipientId,
            String content) {
        validateRequestId(requestId);
        validateUserId(recipientId);
        validateContent(content);
        if (content.isBlank()) {
            throw new IllegalArgumentException("Message content must not be blank.");
        }
        ObjectNode frame = jsonFrame("CHAT_SEND_REQUEST", requestId);
        frame.put("recipientId", recipientId);
        frame.put("contentBase64", encodeText(content));
        return writeJsonFrame(frame);
    }

    public static JsonSendRequest decodeJsonSendRequest(String line) throws IOException {
        ObjectNode frame = parseJsonFrame(line);
        if (!"CHAT_SEND_REQUEST".equals(requiredText(frame, "type"))) {
            throw new IOException("Malformed JSON send request.");
        }
        String requestId = parseRequestId(requiredText(frame, "requestId"));
        int recipientId = requiredJsonPositiveInt(frame, "recipientId");
        String content = decodeText(requiredText(frame, "contentBase64"));
        if (content.isBlank()) {
            throw new IOException("Message content must not be blank.");
        }
        return new JsonSendRequest(requestId, recipientId, content);
    }

    public static boolean isJsonSendRequest(String line) {
        if (line == null || !line.stripLeading().startsWith("{")) {
            return false;
        }
        try {
            JsonNode frame = JSON.readTree(line);
            return frame != null && "CHAT_SEND_REQUEST".equals(frame.path("type").asText());
        } catch (IOException e) {
            return false;
        }
    }

    public static String encodeJsonAck(String requestId, ChatMessageInfo message) {
        ObjectNode frame = jsonFrame("CHAT_MESSAGE_ACK", requestId);
        appendJsonMessage(frame, message);
        return writeJsonFrame(frame);
    }

    public static String encodeJsonEvent(ChatMessageInfo message) {
        ObjectNode frame = JSON.createObjectNode();
        frame.put("type", "CHAT_MESSAGE_EVENT");
        appendJsonMessage(frame, message);
        return writeJsonFrame(frame);
    }

    public static String encodeJsonError(String requestId, String code, String message) {
        validateRequestId(requestId);
        if (code == null || !code.matches("[A-Z_]{1,32}") || message == null) {
            throw new IllegalArgumentException("Invalid protocol error.");
        }
        ObjectNode frame = jsonFrame("CHAT_MESSAGE_ERROR", requestId);
        frame.put("code", code);
        frame.put("message", message);
        return writeJsonFrame(frame);
    }

    public static boolean isJsonMessageFrame(String line) {
        if (line == null || !line.stripLeading().startsWith("{")) {
            return false;
        }
        try {
            JsonNode frame = JSON.readTree(line);
            String type = frame == null ? "" : frame.path("type").asText();
            return type.startsWith("CHAT_MESSAGE_");
        } catch (IOException e) {
            return false;
        }
    }

    public static JsonServerFrame decodeJsonServerFrame(String line) throws IOException {
        ObjectNode frame = parseJsonFrame(line);
        String type = requiredText(frame, "type");
        return switch (type) {
            case "CHAT_MESSAGE_ACK" -> new JsonAck(
                    parseRequestId(requiredText(frame, "requestId")),
                    readJsonMessage(frame));
            case "CHAT_MESSAGE_EVENT" -> new JsonEvent(readJsonMessage(frame));
            case "CHAT_MESSAGE_ERROR" -> {
                String requestId = parseRequestId(requiredText(frame, "requestId"));
                String code = requiredText(frame, "code");
                if (!code.matches("[A-Z_]{1,32}")) {
                    throw new IOException("Malformed message error code.");
                }
                yield new JsonError(requestId, code, requiredText(frame, "message"));
            }
            default -> throw new IOException("Unknown JSON message frame.");
        };
    }

    private static void appendJsonMessage(ObjectNode frame, ChatMessageInfo message) {
        frame.put("id", message.id());
        frame.put("senderId", message.senderId());
        frame.put("recipientId", message.recipientId());
        frame.put("senderNameBase64", encodeText(message.senderName()));
        frame.put("contentBase64", encodeText(message.content()));
        frame.put("sentAt", message.sentAt().toString());
        frame.put("read", message.read());
        frame.put("deliveryStatus", message.deliveryStatus().name());
        frame.put("duplicate", message.duplicate());
    }

    private static JsonMessage readJsonMessage(JsonNode frame) throws IOException {
        int messageId = requiredJsonPositiveInt(frame, "id");
        int senderId = requiredJsonPositiveInt(frame, "senderId");
        int recipientId = requiredJsonPositiveInt(frame, "recipientId");
        String senderName = decodeText(requiredText(frame, "senderNameBase64"));
        String content = decodeText(requiredText(frame, "contentBase64"));
        LocalDateTime sentAt = parseTime(requiredText(frame, "sentAt"));
        boolean read = requiredBoolean(frame, "read");
        boolean duplicate = requiredBoolean(frame, "duplicate");
        MessageDeliveryStatus status =
                parseDeliveryStatus(requiredText(frame, "deliveryStatus"));
        if (senderName.isBlank()) {
            throw new IOException("Message sender name must not be blank.");
        }
        return new JsonMessage(
                messageId,
                senderId,
                recipientId,
                senderName,
                content,
                sentAt,
                read,
                status,
                duplicate);
    }

    private static int requiredJsonPositiveInt(JsonNode frame, String name) throws IOException {
        JsonNode value = frame.get(name);
        if (value == null || !value.isIntegralNumber()
                || value.longValue() <= 0 || value.longValue() > Integer.MAX_VALUE) {
            throw new IOException("Missing or malformed " + name + " ID.");
        }
        return value.intValue();
    }

    private static ObjectNode jsonFrame(String type, String requestId) {
        validateRequestId(requestId);
        ObjectNode frame = JSON.createObjectNode();
        frame.put("type", type);
        frame.put("requestId", requestId);
        return frame;
    }

    private static ObjectNode parseJsonFrame(String line) throws IOException {
        if (line == null || line.isBlank()
                || line.getBytes(StandardCharsets.UTF_8).length > MAX_FRAME_BYTES) {
            throw new IOException("Malformed or oversized JSON message frame.");
        }
        JsonNode frame;
        try {
            frame = JSON.readTree(line);
        } catch (IOException e) {
            throw new IOException("Malformed JSON message frame.", e);
        }
        if (frame == null || !frame.isObject()) {
            throw new IOException("JSON message frame must be an object.");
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

    private static boolean requiredBoolean(JsonNode frame, String name) throws IOException {
        JsonNode value = frame.get(name);
        if (value == null || !value.isBoolean()) {
            throw new IOException("Missing or malformed " + name + ".");
        }
        return value.booleanValue();
    }

    private static String writeJsonFrame(ObjectNode frame) {
        try {
            String line = JSON.writeValueAsString(frame);
            if (line.getBytes(StandardCharsets.UTF_8).length > MAX_FRAME_BYTES) {
                throw new IllegalArgumentException("JSON message frame is too large.");
            }
            return line;
        } catch (IOException e) {
            throw new IllegalArgumentException("Could not encode JSON message frame.", e);
        }
    }

    public static SendRequest decodeSendRequest(String line) throws IOException {
        String[] parts = split(line, 4, SEND);
        String requestId = parseRequestId(parts[1]);
        int recipientId = parseUserId(parts[2], "recipient");
        String content = decodeText(parts[3]);
        if (content.isBlank()) {
            throw new IOException("Message content must not be blank.");
        }
        return new SendRequest(requestId, recipientId, content);
    }

    public static String encodeHistoryRequest(String requestId, int peerId, int limit) {
        validateRequestId(requestId);
        validateUserId(peerId);
        if (limit < 1 || limit > 500) {
            throw new IllegalArgumentException("History limit must be between 1 and 500.");
        }
        return HISTORY + "|" + requestId + "|" + peerId + "|" + limit;
    }

    public static HistoryRequest decodeHistoryRequest(String line) throws IOException {
        String[] parts = split(line, 4, HISTORY);
        String requestId = parseRequestId(parts[1]);
        int peerId = parseUserId(parts[2], "peer");
        int limit;
        try {
            limit = Integer.parseInt(parts[3]);
        } catch (NumberFormatException e) {
            throw new IOException("Malformed history limit.", e);
        }
        if (limit < 1 || limit > 500) {
            throw new IOException("History limit must be between 1 and 500.");
        }
        return new HistoryRequest(requestId, peerId, limit);
    }

    public static String encodeReadRequest(String requestId, int messageId) {
        validateRequestId(requestId);
        validateUserId(messageId);
        return READ + "|" + requestId + "|" + messageId;
    }

    public static ReadRequest decodeReadRequest(String line) throws IOException {
        String[] parts = split(line, 3, READ);
        return new ReadRequest(parseRequestId(parts[1]), parseUserId(parts[2], "message"));
    }

    public static String encodeAck(String requestId, ChatMessageInfo message) {
        return "CHAT_ACK|" + requestId + "|" + message.id() + "|" + message.senderId()
                + "|" + message.recipientId() + "|" + message.sentAt() + "|"
                + message.deliveryStatus().name();
    }

    public static String encodeEvent(ChatMessageInfo message) {
        return "CHAT_EVENT|" + message.id() + "|" + message.senderId() + "|"
                + message.recipientId() + "|" + message.sentAt() + "|"
                + (message.read() ? "READ" : "UNREAD") + "|"
                + message.deliveryStatus().name() + "|" + encodeText(message.content());
    }

    public static String encodeHistoryBegin(String requestId, int peerId) {
        return "CHAT_HISTORY_BEGIN|" + requestId + "|" + peerId;
    }

    public static String encodeHistoryItem(String requestId, ChatMessageInfo message) {
        return "CHAT_HISTORY_ITEM|" + requestId + "|" + message.id() + "|"
                + message.senderId() + "|" + message.recipientId() + "|"
                + message.sentAt() + "|" + (message.read() ? "READ" : "UNREAD") + "|"
                + message.deliveryStatus().name() + "|" + encodeText(message.content());
    }

    public static String encodeHistoryEnd(String requestId) {
        return "CHAT_HISTORY_END|" + requestId;
    }

    public static String encodeReadAck(String requestId, int messageId, boolean read) {
        return "CHAT_READ_ACK|" + requestId + "|" + messageId + "|" + read;
    }

    public static String encodeError(String requestId, String code, String message) {
        validateRequestId(requestId);
        if (code == null || !code.matches("[A-Z_]{1,32}")) {
            throw new IllegalArgumentException("Invalid protocol error code.");
        }
        return "CHAT_ERROR|" + requestId + "|" + code + "|" + encodeText(message);
    }

    public static ServerFrame decodeServerFrame(String line) throws IOException {
        if (line == null || line.length() > MAX_MESSAGE_BYTES * 2) {
            throw new IOException("Malformed or oversized chat frame.");
        }
        String[] parts = line.split("\\|", -1);
        try {
            return switch (parts[0]) {
                case "CHAT_ACK" -> {
                    requireParts(parts, 7);
                    yield new Ack(
                            parseRequestId(parts[1]),
                            parsePositiveInt(parts[2], "message"),
                            parseUserId(parts[3], "sender"),
                            parseUserId(parts[4], "recipient"),
                            parseTime(parts[5]),
                            parseDeliveryStatus(parts[6]));
                }
                case "CHAT_EVENT" -> {
                    requireParts(parts, 8);
                    yield new Event(
                            parsePositiveInt(parts[1], "message"),
                            parseUserId(parts[2], "sender"),
                            parseUserId(parts[3], "recipient"),
                            parseTime(parts[4]),
                            parseReadStatus(parts[5]),
                            parseDeliveryStatus(parts[6]),
                            decodeText(parts[7]));
                }
                case "CHAT_HISTORY_BEGIN" -> {
                    requireParts(parts, 3);
                    yield new HistoryBegin(
                            parseRequestId(parts[1]),
                            parseUserId(parts[2], "peer"));
                }
                case "CHAT_HISTORY_ITEM" -> {
                    requireParts(parts, 9);
                    yield new HistoryItem(
                            parseRequestId(parts[1]),
                            parsePositiveInt(parts[2], "message"),
                            parseUserId(parts[3], "sender"),
                            parseUserId(parts[4], "recipient"),
                            parseTime(parts[5]),
                            parseReadStatus(parts[6]),
                            parseDeliveryStatus(parts[7]),
                            decodeText(parts[8]));
                }
                case "CHAT_HISTORY_END" -> {
                    requireParts(parts, 2);
                    yield new HistoryEnd(parseRequestId(parts[1]));
                }
                case "CHAT_READ_ACK" -> {
                    requireParts(parts, 4);
                    if (!"true".equals(parts[3]) && !"false".equals(parts[3])) {
                        throw new IOException("Malformed read acknowledgement.");
                    }
                    yield new ReadAck(
                            parseRequestId(parts[1]),
                            parsePositiveInt(parts[2], "message"),
                            Boolean.parseBoolean(parts[3]));
                }
                case "CHAT_ERROR" -> {
                    requireParts(parts, 4);
                    if (!parts[2].matches("[A-Z_]{1,32}")) {
                        throw new IOException("Malformed error code.");
                    }
                    yield new Error(
                            parseRequestId(parts[1]),
                            parts[2],
                            decodeText(parts[3]));
                }
                default -> throw new IOException("Unknown chat frame.");
            };
        } catch (IllegalArgumentException e) {
            throw new IOException("Malformed chat frame.", e);
        }
    }

    public static String encodeText(String text) {
        validateContent(text);
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(text.getBytes(StandardCharsets.UTF_8));
    }

    private static String decodeText(String encoded) throws IOException {
        try {
            byte[] bytes = Base64.getUrlDecoder().decode(encoded);
            if (bytes.length > MAX_MESSAGE_BYTES) {
                throw new IOException("Message content is too large.");
            }
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (IllegalArgumentException | CharacterCodingException e) {
            throw new IOException("Malformed encoded message content.", e);
        }
    }

    private static String[] split(String line, int count, String marker) throws IOException {
        if (line == null || line.length() > MAX_MESSAGE_BYTES * 2) {
            throw new IOException("Malformed or oversized request.");
        }
        String[] parts = line.split("\\|", -1);
        if (parts.length != count || !marker.equals(parts[0])) {
            throw new IOException("Malformed " + marker + " request.");
        }
        return parts;
    }

    private static void requireParts(String[] parts, int count) throws IOException {
        if (parts.length != count) {
            throw new IOException("Malformed chat frame.");
        }
    }

    private static String parseRequestId(String value) throws IOException {
        if (value == null || !value.matches("[A-Za-z0-9-]{1,64}")) {
            throw new IOException("Malformed request ID.");
        }
        return value;
    }

    private static void validateRequestId(String value) {
        if (value == null || !value.matches("[A-Za-z0-9-]{1,64}")) {
            throw new IllegalArgumentException("Invalid request ID.");
        }
    }

    private static int parseUserId(String value, String label) throws IOException {
        return parsePositiveInt(value, label);
    }

    private static int parsePositiveInt(String value, String label) throws IOException {
        try {
            int parsed = Integer.parseInt(value);
            if (parsed <= 0) {
                throw new IOException(label + " ID must be positive.");
            }
            return parsed;
        } catch (NumberFormatException e) {
            throw new IOException("Malformed " + label + " ID.", e);
        }
    }

    private static LocalDateTime parseTime(String value) throws IOException {
        try {
            return LocalDateTime.parse(value);
        } catch (RuntimeException e) {
            throw new IOException("Malformed message timestamp.", e);
        }
    }

    private static boolean parseReadStatus(String value) throws IOException {
        if ("READ".equals(value)) {
            return true;
        }
        if ("UNREAD".equals(value)) {
            return false;
        }
        throw new IOException("Malformed read status.");
    }

    private static MessageDeliveryStatus parseDeliveryStatus(String value) throws IOException {
        try {
            return MessageDeliveryStatus.valueOf(value);
        } catch (IllegalArgumentException e) {
            throw new IOException("Malformed delivery status.", e);
        }
    }

    private static void validateUserId(int id) {
        if (id <= 0) {
            throw new IllegalArgumentException("ID must be positive.");
        }
    }

    private static void validateContent(String content) {
        if (content == null
                || content.getBytes(StandardCharsets.UTF_8).length > MAX_MESSAGE_BYTES) {
            throw new IllegalArgumentException("Message content is null or too large.");
        }
    }

    public record SendRequest(String requestId, int recipientId, String content) {
    }

    public record JsonSendRequest(String requestId, int recipientId, String content) {
    }

    public sealed interface JsonServerFrame permits JsonAck, JsonEvent, JsonError {
    }

    public record JsonAck(String requestId, JsonMessage message) implements JsonServerFrame {
    }

    public record JsonEvent(JsonMessage message) implements JsonServerFrame {
    }

    public record JsonError(String requestId, String code, String message)
            implements JsonServerFrame {
    }

    public record JsonMessage(
            int messageId,
            int senderId,
            int recipientId,
            String senderName,
            String content,
            LocalDateTime sentAt,
            boolean read,
            MessageDeliveryStatus deliveryStatus,
            boolean duplicate) {
    }

    public record HistoryRequest(String requestId, int peerId, int limit) {
    }

    public record ReadRequest(String requestId, int messageId) {
    }

    public sealed interface ServerFrame permits Ack, Event, HistoryBegin, HistoryItem,
            HistoryEnd, ReadAck, Error {
    }

    public record Ack(
            String requestId,
            int messageId,
            int senderId,
            int recipientId,
            LocalDateTime sentAt,
            MessageDeliveryStatus deliveryStatus) implements ServerFrame {
    }

    public record Event(
            int messageId,
            int senderId,
            int recipientId,
            LocalDateTime sentAt,
            boolean read,
            MessageDeliveryStatus deliveryStatus,
            String content) implements ServerFrame {
    }

    public record HistoryBegin(String requestId, int peerId) implements ServerFrame {
    }

    public record HistoryItem(
            String requestId,
            int messageId,
            int senderId,
            int recipientId,
            LocalDateTime sentAt,
            boolean read,
            MessageDeliveryStatus deliveryStatus,
            String content) implements ServerFrame {
    }

    public record HistoryEnd(String requestId) implements ServerFrame {
    }

    public record ReadAck(String requestId, int messageId, boolean read) implements ServerFrame {
    }

    public record Error(String requestId, String code, String message) implements ServerFrame {
    }
}
