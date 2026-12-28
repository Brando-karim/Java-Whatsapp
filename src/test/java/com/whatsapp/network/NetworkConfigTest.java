package com.whatsapp.network;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@ResourceLock(Resources.SYSTEM_PROPERTIES)
class NetworkConfigTest {

    private String previousHost;
    private String previousPort;

    @BeforeEach
    void saveProperties() {
        previousHost = System.getProperty(NetworkConfig.HOST_PROPERTY);
        previousPort = System.getProperty(NetworkConfig.PORT_PROPERTY);
    }

    @AfterEach
    void restoreProperties() {
        restore(NetworkConfig.HOST_PROPERTY, previousHost);
        restore(NetworkConfig.PORT_PROPERTY, previousPort);
    }

    @Test
    void usesCallerProvidedDefaultsWhenPropertiesAreMissing() {
        System.clearProperty(NetworkConfig.HOST_PROPERTY);
        System.clearProperty(NetworkConfig.PORT_PROPERTY);

        assertEquals("0.0.0.0", NetworkConfig.readHost("0.0.0.0"));
        assertEquals(5000, NetworkConfig.readPort(5000));
    }

    @Test
    void readsConfiguredHostAndPort() {
        System.setProperty(NetworkConfig.HOST_PROPERTY, "192.168.1.42");
        System.setProperty(NetworkConfig.PORT_PROPERTY, "6001");

        assertEquals("192.168.1.42", NetworkConfig.readHost("localhost"));
        assertEquals(6001, NetworkConfig.readPort(5000));
    }

    @Test
    void rejectsInvalidHostAndPortValues() {
        System.setProperty(NetworkConfig.HOST_PROPERTY, " ");
        assertThrows(IllegalArgumentException.class,
                () -> NetworkConfig.readHost("localhost"));

        System.setProperty(NetworkConfig.PORT_PROPERTY, "not-a-port");
        assertThrows(IllegalArgumentException.class,
                () -> NetworkConfig.readPort(5000));

        System.setProperty(NetworkConfig.PORT_PROPERTY, " ");
        assertThrows(IllegalArgumentException.class,
                () -> NetworkConfig.readPort(5000));

        System.setProperty(NetworkConfig.PORT_PROPERTY, "65536");
        assertThrows(IllegalArgumentException.class,
                () -> NetworkConfig.readPort(5000));
    }

    private static void restore(String property, String value) {
        if (value == null) {
            System.clearProperty(property);
        } else {
            System.setProperty(property, value);
        }
    }
}
