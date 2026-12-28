package com.whatsapp.DAO;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Base64;

public final class Passwords {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String PREFIX = "pbkdf2-sha256$600000$";

    private Passwords() {}

    private static byte[] derive(String password, byte[] salt) {
        var spec = new PBEKeySpec(password.toCharArray(), salt, 600_000, 256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Password hashing unavailable", e);
        } finally {
            spec.clearPassword();
        }
    }

    static String hash(String password) {
        byte[] salt = new byte[16];
        RANDOM.nextBytes(salt);
        var encoder = Base64.getEncoder();
        return PREFIX + encoder.encodeToString(salt) + "$"
                + encoder.encodeToString(derive(password, salt));
    }

    public static boolean matches(String password, String stored) {
        if (stored == null || !stored.startsWith(PREFIX)) return false;
        String[] fields = stored.substring(PREFIX.length()).split("\\$", -1);
        if (fields.length != 2) return false;
        try {
            var decoder = Base64.getDecoder();
            return MessageDigest.isEqual(decoder.decode(fields[1]),
                    derive(password, decoder.decode(fields[0])));
        } catch (IllegalArgumentException malformed) {
            return false;
        }
    }

    // Called inside the schema transaction. The marker distinguishes legacy
    // passwords even when a user chose a string resembling an encoded hash.
    static void migrate(Connection db) throws SQLException {
        try (var select = db.createStatement();
             var rows = select.executeQuery(
                     "SELECT id, motdepasse FROM utilisateur WHERE password_version = 0");
             var update = db.prepareStatement(
                     "UPDATE utilisateur SET motdepasse=?, password_version=1 WHERE id=?")) {
            while (rows.next()) {
                update.setString(1, hash(rows.getString(2)));
                update.setInt(2, rows.getInt(1));
                update.executeUpdate();
            }
        }
    }
}
