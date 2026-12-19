package com.whatsapp.protocol;

import com.whatsapp.model.ChatMessageInfo;
import com.whatsapp.model.MessageDeliveryStatus;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChatProtocolTest {

    @Test
    void sendRequestRoundTripsUnicodeAndLineSeparators() throws Exception {
        String text = "Bonjour | Zoë 李\nsecond line";
        String request = ChatProtocol.encodeSendRequest("request-1", 42, text);

        ChatProtocol.SendRequest decoded = ChatProtocol.decodeSendRequest(request);

        assertEquals("request-1", decoded.requestId());
        assertEquals(42, decoded.recipientId());
        assertEquals(text, decoded.content());
        assertEquals(4, request.split("\\|", -1).length);
    }

    @Test
    void eventFramePreservesIdsTimestampStatusAndContent() throws Exception {
        LocalDateTime sentAt = LocalDateTime.of(2026, 12, 18, 12, 30);
        ChatMessageInfo message = new ChatMessageInfo(
                7, 3, 1, 2, "Alice", "hello|world\n", sentAt,
                false, MessageDeliveryStatus.DELIVERED, false);

        ChatProtocol.Event event = assertInstanceOf(
                ChatProtocol.Event.class,
                ChatProtocol.decodeServerFrame(ChatProtocol.encodeEvent(message)));

        assertEquals(7, event.messageId());
        assertEquals(1, event.senderId());
        assertEquals(2, event.recipientId());
        assertEquals(sentAt, event.sentAt());
        assertFalse(event.read());
        assertEquals(MessageDeliveryStatus.DELIVERED, event.deliveryStatus());
        assertEquals("hello|world\n", event.content());
    }

    @Test
    void malformedRequestsAndFramesAreRejected() {
        assertThrows(IOException.class,
                () -> ChatProtocol.decodeSendRequest("CHAT_SEND|x|1|not-base64%"));
        assertThrows(IOException.class,
                () -> ChatProtocol.decodeHistoryRequest("CHAT_HISTORY|r|1|501"));
        assertThrows(IOException.class,
                () -> ChatProtocol.decodeServerFrame("CHAT_ACK|r|0|1|2|bad|DELIVERED"));
        assertThrows(IllegalArgumentException.class,
                () -> ChatProtocol.encodeSendRequest("r", 1, " \n "));
    }

    @Test
    void errorsEncodeTheirTextWithoutBreakingFraming() throws Exception {
        String line = ChatProtocol.encodeError("request-2", "MESSAGE_NOT_SAVED", "try | again");
        ChatProtocol.Error error = assertInstanceOf(
                ChatProtocol.Error.class,
                ChatProtocol.decodeServerFrame(line));

        assertEquals("request-2", error.requestId());
        assertEquals("MESSAGE_NOT_SAVED", error.code());
        assertEquals("try | again", error.message());
        assertTrue(line.split("\\|", -1).length == 4);
    }
}
