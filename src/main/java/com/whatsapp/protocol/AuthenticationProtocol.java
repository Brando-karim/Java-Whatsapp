package com.whatsapp.protocol;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;

/** Additive JSON authentication frames for desktop clients. */
public final class AuthenticationProtocol {

    private static final ObjectMapper JSON = new ObjectMapper();

    private AuthenticationProtocol() {
    }

    public static String encodeRequest(String email, String password) {
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("Email must not be blank.");
        }
        if (password == null || password.isBlank()) {
            throw new IllegalArgumentException("Password must not be blank.");
        }
        ObjectNode request = JSON.createObjectNode();
        request.put("type", "AUTH");
        request.put("email", email);
        request.put("password", password);
        try {
            return JSON.writeValueAsString(request);
        } catch (IOException e) {
            throw new IllegalArgumentException("Could not encode authentication request.", e);
        }
    }

    public static String encodeRegistration(String name, String email, String phone, String password) {
        return JSON.createObjectNode().put("type", "REGISTER").put("name", name)
                .put("email", email).put("phone", phone).put("password", password).toString();
    }

    public static String validationError(String name, String email, String phone, String password) {
        if (name == null || name.isBlank() || name.length() > 80
                || name.chars().anyMatch(Character::isISOControl)) {
            return "Saisissez un nom valide (80 caractères maximum).";
        }
        if (email == null || email.length() > 254
                || !email.matches("[A-Za-z0-9_+%-]+(?:\\.[A-Za-z0-9_+%-]+)*@[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)+")) {
            return "Adresse e-mail invalide.";
        }
        if (phone != null && !phone.isBlank()
                && !phone.replaceAll("[\\s().-]", "").replaceFirst("^00", "+")
                        .matches("\\+?[0-9]{7,15}")) {
            return "Numéro de téléphone invalide (7 à 15 chiffres).";
        }
        if (password == null || password.isBlank() || password.length() < 10 || password.length() > 256) {
            return "Utilisez un mot de passe de 10 à 256 caractères.";
        }
        return null;
    }

    public static Request decodeRequest(String line) throws IOException {
        if (line == null || line.isBlank()) {
            throw new IOException("Malformed authentication request.");
        }
        JsonNode root;
        try {
            root = JSON.readTree(line);
        } catch (IOException e) {
            throw new IOException("Malformed authentication request.", e);
        }
        if (root == null || !root.isObject()
                || !("AUTH".equals(text(root, "type")) || "REGISTER".equals(text(root, "type")))) {
            throw new IOException("Malformed authentication request.");
        }
        String email = text(root, "email");
        String password = text(root, "password");
        if (email == null || email.isBlank() || password == null || password.isBlank()) {
            throw new IOException("Authentication request is missing credentials.");
        }
        boolean register = "REGISTER".equals(text(root, "type"));
        if (register && root.hasNonNull("phone") && !root.get("phone").isTextual()) {
            throw new IOException("Invalid phone.");
        }
        return new Request(email, password, register, text(root, "name"), text(root, "phone"));
    }

    public static String encodeSuccess(
            int userId,
            String name,
            String email) {
        return encodeSuccess(userId, name, email, null);
    }

    public static String encodeSuccess(int userId, String name, String email, String callToken) {
        ObjectNode response = JSON.createObjectNode();
        if (callToken != null) response.put("callToken", callToken);
        response.put("type", "AUTH_OK");
        ObjectNode user = response.putObject("user");
        user.put("id", userId);
        user.put("name", name);
        user.put("email", email);
        try {
            return JSON.writeValueAsString(response);
        } catch (IOException e) {
            throw new IllegalArgumentException("Could not encode authentication response.", e);
        }
    }

    public static String encodeError(String code, String message) {
        if (!code.matches("[A-Z_]{1,32}") || message == null) {
            throw new IllegalArgumentException("Invalid authentication error.");
        }
        ObjectNode response = JSON.createObjectNode();
        response.put("type", "AUTH_ERROR");
        response.put("code", code);
        response.put("message", message);
        try {
            return JSON.writeValueAsString(response);
        } catch (IOException e) {
            throw new IllegalArgumentException("Could not encode authentication response.", e);
        }
    }

    public static Response decodeResponse(String line) throws IOException {
        if (line == null || line.isBlank()) {
            throw new IOException("Malformed authentication response.");
        }
        JsonNode root;
        try {
            root = JSON.readTree(line);
        } catch (IOException e) {
            throw new IOException("Malformed authentication response.", e);
        }
        if (root == null || !root.isObject()) {
            throw new IOException("Malformed authentication response.");
        }
        String type = text(root, "type");
        if ("AUTH_OK".equals(type)) {
            JsonNode user = root.get("user");
            if (user == null || !user.isObject()) {
                throw new IOException("Malformed authenticated user.");
            }
            JsonNode idNode = user.get("id");
            String name = text(user, "name");
            String email = text(user, "email");
            if (idNode == null || !idNode.isIntegralNumber()
                    || idNode.longValue() <= 0 || idNode.longValue() > Integer.MAX_VALUE
                    || name == null || name.isBlank()
                    || email == null || email.isBlank()) {
                throw new IOException("Malformed authenticated user.");
            }
            return new Response.Success(idNode.intValue(), name, email, text(root, "callToken"));
        }
        if ("AUTH_ERROR".equals(type)) {
            String code = text(root, "code");
            String message = text(root, "message");
            if (code == null || message == null) {
                throw new IOException("Malformed authentication error.");
            }
            return new Response.Failure(code, message);
        }
        throw new IOException("Unknown authentication response.");
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value != null && value.isTextual() ? value.textValue() : null;
    }

    public record Request(String email, String password, boolean register, String name, String phone) {
    }

    public sealed interface Response permits Response.Success, Response.Failure {
        record Success(int id, String name, String email, String callToken) implements Response {
        }

        record Failure(String code, String message) implements Response {
        }
    }
}
