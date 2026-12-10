package com.whatsapp.media;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;
import javax.sound.sampled.TargetDataLine;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Capture du micro et lecture du son (javax.sound.sampled, inclus dans le JDK).
 * Format : PCM 16 kHz, 16 bits, mono.
 */
public class AudioHandler {
    public static final AudioFormat FORMAT = new AudioFormat(16000f, 16, 1, true, false);

    private TargetDataLine mic;
    private volatile boolean capturing;
    private volatile boolean muted;

    private SourceDataLine speaker;
    private volatile boolean playing;
    private final BlockingQueue<byte[]> queue = new ArrayBlockingQueue<>(40);
    private Thread playbackThread;

    // ---------- Capture ----------

    public void startCapture(Consumer<byte[]> onData) throws LineUnavailableException {
        mic = AudioSystem.getTargetDataLine(FORMAT);
        mic.open(FORMAT);
        mic.start();
        capturing = true;
        final TargetDataLine line = mic;
        Thread t = new Thread(() -> {
            byte[] buffer = new byte[1280]; // environ 40 ms
            while (capturing) {
                int n = line.read(buffer, 0, buffer.length);
                if (n > 0 && !muted) {
                    byte[] copy = new byte[n];
                    System.arraycopy(buffer, 0, copy, 0, n);
                    onData.accept(copy);
                }
            }
        }, "audio-capture");
        t.setDaemon(true);
        t.start();
    }

    public void stopCapture() {
        capturing = false;
        if (mic != null) {
            mic.stop();
            mic.close();
            mic = null;
        }
    }

    // ---------- Lecture ----------

    public void startPlayback() throws LineUnavailableException {
        speaker = AudioSystem.getSourceDataLine(FORMAT);
        speaker.open(FORMAT);
        speaker.start();
        playing = true;
        final SourceDataLine line = speaker;
        playbackThread = new Thread(() -> {
            while (playing) {
                try {
                    byte[] data = queue.poll(100, TimeUnit.MILLISECONDS);
                    if (data != null) {
                        line.write(data, 0, data.length);
                    }
                } catch (InterruptedException e) {
                    break;
                }
            }
        }, "audio-playback");
        playbackThread.setDaemon(true);
        playbackThread.start();
    }

    /** Ajoute des donnees a jouer (ignore si la lecture n'est pas demarree). */
    public void play(byte[] data) {
        if (!playing) {
            return;
        }
        if (!queue.offer(data)) {
            queue.poll();       // file pleine : on jette le plus ancien pour limiter le retard
            queue.offer(data);
        }
    }

    public void stopPlayback() {
        playing = false;
        if (playbackThread != null) {
            playbackThread.interrupt();
            playbackThread = null;
        }
        if (speaker != null) {
            speaker.stop();
            speaker.close();
            speaker = null;
        }
        queue.clear();
    }

    // ---------- Commun ----------

    public void setMuted(boolean muted) { this.muted = muted; }
    public boolean isMuted() { return muted; }

    public void stop() {
        stopCapture();
        stopPlayback();
    }
}
