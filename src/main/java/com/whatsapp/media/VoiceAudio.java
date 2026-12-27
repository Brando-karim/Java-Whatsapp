package com.whatsapp.media;

import javax.sound.sampled.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

/** Blocking device operations for voice notes. Call only from a worker thread. */
public final class VoiceAudio {
    private VoiceAudio() {}

    private static AudioFormat format(boolean recording) throws LineUnavailableException {
        // Some devices only expose a native 48 kHz mixer.
        for (int rate : new int[]{16000, 48000, 8000, 32000}) {
            AudioFormat format = new AudioFormat(rate, 16, 1, true, false);
            Class<?> type = recording ? TargetDataLine.class : SourceDataLine.class;
            if (AudioSystem.isLineSupported(new DataLine.Info(type, format))) return format;
        }
        throw new LineUnavailableException();
    }

    public static String record(BooleanSupplier stopped, IntConsumer progress)
            throws LineUnavailableException {
        AudioFormat format = format(true);
        int factor = (int) format.getSampleRate() / VoiceNote.RATE;
        short[] samples = new short[VoiceNote.MAX_SAMPLES];
        int count = 0;
        try (var mic = AudioSystem.getTargetDataLine(format)) {
            mic.open(format);
            if (stopped.getAsBoolean()) return null;
            mic.start();
            byte[] buffer = new byte[320 * factor * 2];
            int sum = 0, pending = 0;
            while (!stopped.getAsBoolean() && count < samples.length) {
                int size = mic.read(buffer, 0, buffer.length);
                if (size <= 0) throw new LineUnavailableException();
                var data = ByteBuffer.wrap(buffer, 0, size).order(ByteOrder.LITTLE_ENDIAN);
                while (data.hasRemaining() && count < samples.length) {
                    sum += data.getShort();
                    if (++pending == factor) {
                        samples[count++] = (short) (sum / factor);
                        pending = sum = 0;
                    }
                }
                progress.accept(count);
            }
        }
        if (count < VoiceNote.RATE / 4) return null;
        return VoiceNote.encode(Arrays.copyOf(samples, count & ~1));
    }

    public static void play(String note, BooleanSupplier stopped, IntConsumer progress)
            throws LineUnavailableException {
        short[] samples = VoiceNote.decode(note);
        AudioFormat format = format(false);
        int factor = (int) format.getSampleRate() / VoiceNote.RATE;
        try (var speaker = AudioSystem.getSourceDataLine(format)) {
            speaker.open(format, 800 * factor * 2);
            speaker.start();
            var buffer = ByteBuffer.allocate(320 * factor * 2).order(ByteOrder.LITTLE_ENDIAN);
            for (int start = 0; start < samples.length && !stopped.getAsBoolean(); start += 320) {
                buffer.clear();
                int end = Math.min(start + 320, samples.length);
                for (int i = start; i < end; i++) {
                    for (int j = 0; j < factor; j++) buffer.putShort(samples[i]);
                }
                speaker.write(buffer.array(), 0, buffer.position());
                progress.accept(end);
            }
            if (stopped.getAsBoolean()) speaker.flush();
            else speaker.drain();
        }
    }
}
