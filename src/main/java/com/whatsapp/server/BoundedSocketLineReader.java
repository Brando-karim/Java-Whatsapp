package com.whatsapp.server;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/** Bounded line reader that counts UTF-8 bytes before allocating the decoded String. */
final class BoundedSocketLineReader implements Closeable {

    public static final int MAX_FRAME_BYTES = 128 * 1024;

    private final InputStream input;

    BoundedSocketLineReader(InputStream input) {
        if (input == null) {
            throw new IllegalArgumentException("Input stream must not be null.");
        }
        this.input = input;
    }

    public String readLine() throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        while (true) {
            int next = input.read();
            if (next == -1) {
                if (line.size() == 0) {
                    return null;
                }
                throw new IOException("Incomplete socket frame.");
            }
            if (next == '\n') {
                byte[] bytes = line.toByteArray();
                if (bytes.length > 0 && bytes[bytes.length - 1] == '\r') {
                    byte[] withoutCarriageReturn = new byte[bytes.length - 1];
                    System.arraycopy(bytes, 0, withoutCarriageReturn, 0, bytes.length - 1);
                    bytes = withoutCarriageReturn;
                }
                try {
                    return StandardCharsets.UTF_8.newDecoder()
                            .onMalformedInput(CodingErrorAction.REPORT)
                            .onUnmappableCharacter(CodingErrorAction.REPORT)
                            .decode(ByteBuffer.wrap(bytes))
                            .toString();
                } catch (CharacterCodingException e) {
                    throw new IOException("Malformed UTF-8 socket frame.", e);
                }
            }
            if (line.size() >= MAX_FRAME_BYTES) {
                throw new IOException("Socket frame exceeds " + MAX_FRAME_BYTES + " bytes.");
            }
            line.write(next);
        }
    }

    @Override
    public void close() throws IOException {
        input.close();
    }
}
