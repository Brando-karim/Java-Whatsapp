package com.whatsapp.protocol;

import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AuthenticationProtocolTest {

    @Test
    void requestRoundTripsCredentialsForDesktopClient() throws Exception {
        String line = AuthenticationProtocol.encodeRequest(
                "alice@example.com",
                "test-password");
        AuthenticationProtocol.Request request =
                AuthenticationProtocol.decodeRequest(line);

        assertEquals("alice@example.com", request.email());
        assertEquals("test-password", request.password());
    }

    @Test
    void successResponseContainsSafeUserFields() throws Exception {
        String line = AuthenticationProtocol.encodeSuccess(
                42, "Zoë", "zoe@example.com");
        AuthenticationProtocol.Response response =
                AuthenticationProtocol.decodeResponse(line);
        AuthenticationProtocol.Response.Success success =
                assertInstanceOf(AuthenticationProtocol.Response.Success.class, response);

        assertEquals(42, success.id());
        assertEquals("Zoë", success.name());
        assertEquals("zoe@example.com", success.email());
        assertFalse(line.contains("password"));
    }

    @Test
    void unknownEmailAndIncorrectPasswordAreDistinguished() throws Exception {
        AuthenticationProtocol.Response unknown =
                AuthenticationProtocol.decodeResponse(
                        AuthenticationProtocol.encodeError(
                                "UNKNOWN_EMAIL",
                                "Cet email n'est pas enregistré."));
        AuthenticationProtocol.Response incorrect =
                AuthenticationProtocol.decodeResponse(
                        AuthenticationProtocol.encodeError(
                                "INCORRECT_PASSWORD",
                                "Mot de passe incorrect."));

        assertEquals("UNKNOWN_EMAIL",
                ((AuthenticationProtocol.Response.Failure) unknown).code());
        assertEquals("INCORRECT_PASSWORD",
                ((AuthenticationProtocol.Response.Failure) incorrect).code());
    }

    @Test
    void malformedResponsesAreRejected() {
        assertThrows(IOException.class,
                () -> AuthenticationProtocol.decodeResponse("{not-json"));
        assertThrows(IOException.class,
                () -> AuthenticationProtocol.decodeResponse(
                        "{\"type\":\"AUTH_OK\",\"user\":{\"id\":\"bad\"}}"));
        assertThrows(IOException.class,
                () -> AuthenticationProtocol.decodeRequest(
                        "{\"type\":\"AUTH\",\"email\":\"alice@example.com\"}"));
    }
}
