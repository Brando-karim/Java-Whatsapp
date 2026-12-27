package com.whatsapp.media;

import java.util.Base64;

/**
 * LOQUI voice v1: 8 kHz mono IMA ADPCM, low nibble first, initial predictor
 * and index zero. Even sample counts keep each packet byte-aligned.
 * The ASCII envelope fits the existing 64 KiB private message limit.
 */
public final class VoiceNote {
    public static final int RATE = 8000;
    public static final int MAX_SECONDS = 12;
    public static final int MAX_SAMPLES = MAX_SECONDS * RATE;
    public static final String PREFIX = "loqui:voice:1:";
    private static final int[] INDEX = {-1, -1, -1, -1, 2, 4, 6, 8};
    private static final int[] STEPS = {
        7,8,9,10,11,12,13,14,16,17,19,21,23,25,28,31,34,37,41,45,50,55,60,66,73,
        80,88,97,107,118,130,143,157,173,190,209,230,253,279,307,337,371,408,449,
        494,544,598,658,724,796,876,963,1060,1166,1282,1411,1552,1707,1878,2066,
        2272,2499,2749,3024,3327,3660,4026,4428,4871,5358,5894,6484,7132,7845,
        8630,9493,10442,11487,12635,13899,15289,16818,18500,20350,22385,24623,
        27086,29794,32767
    };

    private int sample;
    private int index;

    private VoiceNote() {}

    public static boolean valid(String text) {
        return sampleCount(text) > 0;
    }

    public static int sampleCount(String text) {
        if (text == null || !text.startsWith(PREFIX)
                || text.length() > PREFIX.length() + MAX_SAMPLES / 2 * 4 / 3) return 0;
        try {
            var bytes = Base64.getDecoder().decode(text.substring(PREFIX.length()));
            return bytes.length * 2;
        } catch (IllegalArgumentException malformed) {
            return 0;
        }
    }

    public static String encode(short[] pcm) {
        if (pcm.length < 2 || pcm.length > MAX_SAMPLES || pcm.length % 2 != 0) {
            throw new IllegalArgumentException("Invalid recording length");
        }
        VoiceNote state = new VoiceNote();
        byte[] bytes = new byte[pcm.length / 2];
        for (int i = 0; i < pcm.length; i += 2) {
            bytes[i / 2] = (byte) (state.compress(pcm[i]) | state.compress(pcm[i + 1]) << 4);
        }
        return PREFIX + Base64.getEncoder().encodeToString(bytes);
    }

    public static short[] decode(String text) {
        if (!valid(text)) throw new IllegalArgumentException("Invalid voice note");
        byte[] bytes = Base64.getDecoder().decode(text.substring(PREFIX.length()));
        short[] pcm = new short[bytes.length * 2];
        VoiceNote state = new VoiceNote();
        for (int i = 0; i < bytes.length; i++) {
            pcm[2 * i] = state.expand(bytes[i] & 15);
            pcm[2 * i + 1] = state.expand((bytes[i] & 255) >> 4);
        }
        return pcm;
    }

    private int compress(short value) {
        int delta = value - sample;
        int code = delta < 0 ? 8 : 0;
        int remaining = Math.abs(delta);
        int step = STEPS[index];
        for (int bit = 4; bit > 0; bit >>= 1, step >>= 1) {
            if (remaining >= step) {
                remaining -= step;
                code |= bit;
            }
        }
        expand(code);
        return code;
    }

    private short expand(int code) {
        int step = STEPS[index];
        int delta = step >> 3;
        if ((code & 4) != 0) delta += step;
        if ((code & 2) != 0) delta += step >> 1;
        if ((code & 1) != 0) delta += step >> 2;
        sample = Math.clamp(sample + ((code & 8) == 0 ? delta : -delta), -32768, 32767);
        index = Math.clamp(index + INDEX[code & 7], 0, STEPS.length - 1);
        return (short) sample;
    }
}
