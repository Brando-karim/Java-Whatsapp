package com.whatsapp.media;

import com.whatsapp.protocol.ChatProtocol;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VoiceNoteTest {
    @Test
    void fullRecordingFitsAndPreservesTheWaveform() {
        short[] pcm = new short[VoiceNote.MAX_SAMPLES];
        for (int i = 0; i < pcm.length; i++) {
            pcm[i] = (short) (10000 * Math.sin(2 * Math.PI * 330 * i / VoiceNote.RATE));
        }
        String payload = VoiceNote.encode(pcm);
        assertTrue(payload.length() <= ChatProtocol.MAX_MESSAGE_BYTES);
        var decoded = VoiceNote.decode(payload);
        assertEquals(pcm.length, decoded.length);
        long error = 0;
        for (int i = 0; i < pcm.length; i++) error += Math.abs(pcm[i] - decoded[i]);
        assertTrue(error / pcm.length < 300);
    }

    @Test
    void invalidAndOversizedPayloadsCannotStartPlayback() {
        assertFalse(VoiceNote.valid("hello"));
        assertFalse(VoiceNote.valid(VoiceNote.PREFIX));
        assertFalse(VoiceNote.valid(VoiceNote.PREFIX + "invalid!"));
        assertFalse(VoiceNote.valid(VoiceNote.PREFIX + "A".repeat(64004)));
        assertThrows(IllegalArgumentException.class, () -> VoiceNote.decode("not audio"));
        assertThrows(IllegalArgumentException.class, () -> VoiceNote.encode(new short[96002]));
    }
}
