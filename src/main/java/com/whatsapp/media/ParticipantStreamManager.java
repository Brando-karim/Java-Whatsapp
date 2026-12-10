package com.whatsapp.media;

import javax.sound.sampled.LineUnavailableException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;

/**
 * Gere un flux par participant : une ligne audio de lecture par personne
 * (le JDK mixe les lignes) et un callback pour les images video.
 */
public class ParticipantStreamManager {
    private final Map<String, AudioHandler> players = new ConcurrentHashMap<>();
    private final BiConsumer<String, byte[]> onVideo;

    public ParticipantStreamManager(BiConsumer<String, byte[]> onVideo) {
        this.onVideo = onVideo;
    }

    public void handle(MediaPacket packet) {
        String sender = packet.getSender();
        if (packet.getType() == MediaPacket.TYPE_AUDIO) {
            AudioHandler player = players.computeIfAbsent(sender, s -> createPlayer());
            player.play(packet.getData());
        } else if (packet.getType() == MediaPacket.TYPE_VIDEO) {
            onVideo.accept(sender, packet.getData());
        }
    }

    private AudioHandler createPlayer() {
        AudioHandler handler = new AudioHandler();
        try {
            handler.startPlayback();
        } catch (LineUnavailableException | RuntimeException e) {
            System.err.println("[ParticipantStreamManager] Haut-parleur indisponible : " + e.getMessage());
        }
        return handler; // si la lecture n'a pas demarre, play() ignore les donnees
    }

    public void removeParticipant(String name) {
        AudioHandler handler = players.remove(name);
        if (handler != null) {
            handler.stop();
        }
    }

    public void stopAll() {
        for (String name : players.keySet()) {
            removeParticipant(name);
        }
    }
}
