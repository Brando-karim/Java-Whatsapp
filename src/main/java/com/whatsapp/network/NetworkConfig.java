package com.whatsapp.network;

/** Reads the shared JVM properties used by chat server and clients. */
public final class NetworkConfig {

    public static final String HOST_PROPERTY = "whatsapp.server.host";
    public static final String PORT_PROPERTY = "whatsapp.server.port";

    private NetworkConfig() {
    }

    public static String readHost(String defaultHost) {
        String host = System.getProperty(HOST_PROPERTY, defaultHost);
        if (host == null || host.isBlank()) {
            throw new IllegalArgumentException(
                    HOST_PROPERTY + " must not be blank.");
        }
        return host.trim();
    }

    public static int readPort(int defaultPort) {
        String value = System.getProperty(PORT_PROPERTY);
        int port = defaultPort;
        if (value != null) {
            if (value.isBlank()) {
                throw new IllegalArgumentException(
                        PORT_PROPERTY + " must not be blank.");
            }
            try {
                port = Integer.parseInt(value.trim());
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(
                        PORT_PROPERTY + " must be an integer.", e);
            }
        }
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException(
                    PORT_PROPERTY + " must be between 1 and 65535.");
        }
        return port;
    }
}
