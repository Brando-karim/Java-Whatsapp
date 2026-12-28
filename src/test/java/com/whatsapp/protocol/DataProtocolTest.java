package com.whatsapp.protocol;

import com.whatsapp.model.ChatMessageInfo;
import com.whatsapp.model.ContactInfo;
import com.whatsapp.model.GroupInfo;
import com.whatsapp.model.MessageDeliveryStatus;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.List;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DataProtocolTest {

    @Test
    void roundTripsContactsAndHistoryRequests() throws Exception {
        DataProtocol.Request contacts = DataProtocol.decodeRequest(
                DataProtocol.encodeContactsRequest("contacts-1"));
        assertEquals(new DataProtocol.ContactsRequest("contacts-1"), contacts);

        DataProtocol.Request history = DataProtocol.decodeRequest(
                DataProtocol.encodeHistoryRequest("history-1", 7, 100));
        assertEquals(new DataProtocol.HistoryRequest("history-1", 7, 100), history);

        DataProtocol.Request addContact = DataProtocol.decodeRequest(
                DataProtocol.encodeAddContactRequest("add-1", 7));
        assertEquals(new DataProtocol.AddContactRequest("add-1", 7), addContact);
    }

    @Test
    void roundTripsSafeContactAndMessageResponseData() throws Exception {
        LocalDateTime sentAt = LocalDateTime.of(2026, 4, 12, 10, 30);
        DataProtocol.Response contact = DataProtocol.decodeResponse(
                DataProtocol.encodeContact("contacts-2", new ContactInfo(8, "Zoë 李", true)));
        DataProtocol.ContactItemResponse decodedContact =
                assertInstanceOf(DataProtocol.ContactItemResponse.class, contact);
        assertEquals(new ContactInfo(8, "Zoë 李", true), decodedContact.contact());

        DataProtocol.Response added = DataProtocol.decodeResponse(
                DataProtocol.encodeAddContactOk(
                        "add-2", new ContactInfo(8, "Zoë 李", true)));
        DataProtocol.AddContactOk decodedAdded =
                assertInstanceOf(DataProtocol.AddContactOk.class, added);
        assertEquals(new ContactInfo(8, "Zoë 李", true), decodedAdded.contact());

        ChatMessageInfo message = new ChatMessageInfo(
                13, 2, 8, 7, "Zoë 李", "hello", sentAt, false,
                MessageDeliveryStatus.PERSISTED, false);
        DataProtocol.Response history = DataProtocol.decodeResponse(
                DataProtocol.encodeHistoryItem("history-2", 8, message));
        DataProtocol.HistoryItemResponse decodedHistory =
                assertInstanceOf(DataProtocol.HistoryItemResponse.class, history);
        assertEquals(8, decodedHistory.contactId());
        assertEquals(message.content(), decodedHistory.message().content());
        assertEquals(message.senderId(), decodedHistory.message().senderId());
        assertEquals(sentAt, decodedHistory.message().sentAt());
        assertEquals(
                MessageDeliveryStatus.PERSISTED,
                decodedHistory.message().deliveryStatus());
    }

    @Test
    void rejectsMalformedAndOutOfRangeRequests() {
        assertThrows(IOException.class,
                () -> DataProtocol.decodeRequest("{\"type\":\"HISTORY_REQUEST\"}"));
        assertThrows(IllegalArgumentException.class,
                () -> DataProtocol.encodeHistoryRequest("history-3", 7, 501));
    }

    @Test
    void maximumMessageFitsWithinOneBoundedJsonHistoryFrame() throws Exception {
        String content = "x".repeat(ChatProtocol.MAX_MESSAGE_BYTES);
        ChatMessageInfo message = new ChatMessageInfo(
                14, 2, 8, 7, "Alice", content, LocalDateTime.now(), false,
                MessageDeliveryStatus.PERSISTED, false);

        String frame = DataProtocol.encodeHistoryItem("history-4", 8, message);

        assertTrue(frame.getBytes(java.nio.charset.StandardCharsets.UTF_8).length
                <= DataProtocol.MAX_FRAME_BYTES);
        DataProtocol.HistoryItemResponse decoded = assertInstanceOf(
                DataProtocol.HistoryItemResponse.class,
                DataProtocol.decodeResponse(frame));
        assertEquals(content, decoded.message().content());
    }

    @Test
    void roundTripsGroupRequestsAndMembershipResponses() throws Exception {
        DataProtocol.Request createRequest = DataProtocol.decodeRequest(
                DataProtocol.encodeGroupCreateRequest(
                        "group-create-1", "Family 李", List.of(2, 3)));
        assertEquals(
                new DataProtocol.GroupCreateRequest(
                        "group-create-1", "Family 李", List.of(2, 3)),
                createRequest);
        assertEquals(
                new DataProtocol.GroupsRequest("groups-1"),
                DataProtocol.decodeRequest(DataProtocol.encodeGroupsRequest("groups-1")));

        GroupInfo group = new GroupInfo(
                9,
                "Family 李",
                List.of(
                        new ContactInfo(1, "Alice", true),
                        new ContactInfo(2, "Zoë", false)));
        DataProtocol.GroupsResponse decoded = assertInstanceOf(
                DataProtocol.GroupsResponse.class,
                DataProtocol.decodeResponse(
                        DataProtocol.encodeGroupsResponse("groups-1", List.of(group))));
        assertEquals(List.of(group), decoded.groups());

        DataProtocol.GroupCreated created = assertInstanceOf(
                DataProtocol.GroupCreated.class,
                DataProtocol.decodeResponse(
                        DataProtocol.encodeGroupCreated("group-create-1", group)));
        assertEquals(group, created.group());
    }

    @Test
    void rejectsDuplicateGroupMemberIds() {
        assertThrows(IllegalArgumentException.class,
                () -> DataProtocol.encodeGroupCreateRequest(
                        "group-create-2", "Group", List.of(2, 2)));
    }
}
