package com.whatsapp.server;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BoundedSocketLineReaderTest {

    @Test
    void readsNormalAndUtf8Frames() throws Exception {
        try (var input = new BoundedSocketLineReader(
                new ByteArrayInputStream("Bonjour Zoë 李\n".getBytes(StandardCharsets.UTF_8)))) {
            assertEquals("Bonjour Zoë 李", input.readLine());
            assertNull(input.readLine());
        }
    }

    @Test
    void countsUtf8CharactersByEncodedByteLength() throws Exception {
        String exactUtf8 = "é".repeat(BoundedSocketLineReader.MAX_FRAME_BYTES / 2);
        byte[] bytes = (exactUtf8 + "\n").getBytes(StandardCharsets.UTF_8);
        assertEquals(BoundedSocketLineReader.MAX_FRAME_BYTES + 1, bytes.length);

        try (var input = new BoundedSocketLineReader(
                new ByteArrayInputStream(bytes))) {
            assertEquals(exactUtf8, input.readLine());
        }
    }

    @Test
    void acceptsFrameExactlyAtByteLimit() throws Exception {
        String exact = "a".repeat(BoundedSocketLineReader.MAX_FRAME_BYTES);
        try (var input = new BoundedSocketLineReader(
                new ByteArrayInputStream((exact + "\n").getBytes(StandardCharsets.UTF_8)))) {
            assertEquals(exact, input.readLine());
        }
    }

    @Test
    void rejectsFrameAboveByteLimit() {
        String oversized = "a".repeat(BoundedSocketLineReader.MAX_FRAME_BYTES + 1);
        try (var input = new BoundedSocketLineReader(
                new ByteArrayInputStream((oversized + "\n").getBytes(StandardCharsets.UTF_8)))) {
            assertThrows(IOException.class, input::readLine);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    @Test
    void rejectsIncompleteFrameAtEndOfStream() {
        try (var input = new BoundedSocketLineReader(
                new ByteArrayInputStream("unfinished".getBytes(StandardCharsets.UTF_8)))) {
            assertThrows(IOException.class, input::readLine);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    @Test
    void rejectsMalformedUtf8Frame() {
        byte[] malformed = new byte[] {'A', (byte) 0xC3, (byte) 0x28, '\n'};
        try (var input = new BoundedSocketLineReader(
                new ByteArrayInputStream(malformed))) {
            assertThrows(IOException.class, input::readLine);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }
}
