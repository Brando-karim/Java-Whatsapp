package com.whatsapp.media;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Paquet unique echange sur la connexion TCP de communication.
 * Format : type (1 octet) | expediteur (UTF) | timestamp (long) | taille (int) | donnees
 */
public final class MediaPacket {
    public static final byte TYPE_SIGNAL = 0;
    public static final byte TYPE_AUDIO = 1;
    public static final byte TYPE_VIDEO = 2;
    private static final int MAX_SIZE = 4 * 1024 * 1024;

    private final byte type;
    private final String sender;
    private final long timestamp;
    private final byte[] data;

    public MediaPacket(byte type, String sender, long timestamp, byte[] data) {
        this.type = type;
        this.sender = sender == null ? "" : sender;
        this.timestamp = timestamp;
        this.data = data;
    }

    public MediaPacket(byte type, String sender, byte[] data) {
        this(type, sender, System.currentTimeMillis(), data);
    }

    public static MediaPacket signal(String text) {
        return new MediaPacket(TYPE_SIGNAL, "", text.getBytes(StandardCharsets.UTF_8));
    }

    public byte getType() { return type; }
    public String getSender() { return sender; }
    public long getTimestamp() { return timestamp; }
    public byte[] getData() { return data; }
    public String getText() { return new String(data, StandardCharsets.UTF_8); }

    public void writeTo(DataOutputStream out) throws IOException {
        synchronized (out) {
            out.writeByte(type);
            out.writeUTF(sender);
            out.writeLong(timestamp);
            out.writeInt(data.length);
            out.write(data);
            out.flush();
        }
    }

    public static MediaPacket readFrom(DataInputStream in) throws IOException {
        byte type = in.readByte();
        String sender = in.readUTF();
        long timestamp = in.readLong();
        int length = in.readInt();
        if (length < 0 || length > MAX_SIZE) {
            throw new IOException("Taille de paquet invalide : " + length);
        }
        byte[] data = new byte[length];
        in.readFully(data);
        return new MediaPacket(type, sender, timestamp, data);
    }
}
