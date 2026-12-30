package com.freshmilk.dairy;

import static com.freshmilk.dairy.In.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.sql.SQLException;
import java.time.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** Passwords, sessions and limits on repeated attempts. */
class Auth {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int ROUNDS = 600_000;
    private static final HexFormat HEX = HexFormat.of();
    private static final Map<String, long[]> TRIES = new ConcurrentHashMap<>();

    record Hash(String salt, String hash) { }
    static String good(In in) { Object p = in.raw("password"); if (!(p instanceof String s) || s.length() < 8 || s.length() > 200) throw fail("Use a password of at least 8 characters."); return s; }
    static Hash hash(String password) { String salt = random(16); return new Hash(salt, derive(password, salt)); }
    private static String derive(String password, String salt) {
        try { return HEX.formatHex(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(new PBEKeySpec(password.toCharArray(), salt.getBytes(StandardCharsets.UTF_8), ROUNDS, 256)).getEncoded()); }
        catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
    }
    static boolean matches(Map<String, Object> user, Object password) {
        boolean real = user != null && user.get("pw_hash") != null;
        String given = password instanceof String s && !s.isEmpty() && s.length() <= 200 ? s : "x", made = derive(given, real ? (String) user.get("pw_salt") : "none");
        return real && MessageDigest.isEqual(made.getBytes(StandardCharsets.UTF_8), ((String) user.get("pw_hash")).getBytes(StandardCharsets.UTF_8));
    }
    static String random(int bytes) { byte[] b = new byte[bytes]; RANDOM.nextBytes(b); return HEX.formatHex(b); }
    static String sha(String v) { try { return HEX.formatHex(MessageDigest.getInstance("SHA-256").digest(v.getBytes(StandardCharsets.UTF_8))); } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); } }

    static void limit(String key, int max, int minutes) {
        long now = System.currentTimeMillis();
        if (TRIES.size() > 20_000) TRIES.values().removeIf(t -> t[1] < now);
        long[] t = TRIES.compute(key, (k, v) -> v == null || v[1] < now ? new long[] {1, now + minutes * 60_000L} : new long[] {v[0] + 1, v[1]});
        if (t[0] > max) throw fail("Too many attempts. Wait 15 minutes and try again.");
    }
    static void clear(String key) { TRIES.remove(key); }

    static void setPassword(Db.Tx tx, long user, Hash h) throws SQLException {
        tx.run("UPDATE users SET pw_salt = ?, pw_hash = ? WHERE id = ?", h.salt(), h.hash(), user);
        tx.run("DELETE FROM sessions WHERE user_id = ?", user);
    }
    static int days(String role) { return "admin".equals(role) || "staff".equals(role) ? 1 : 30; }
    static String startSession(Db.Tx tx, long user, String role) throws SQLException {
        String token = random(32);
        tx.run("DELETE FROM sessions WHERE expires < now()");
        tx.run("INSERT INTO sessions VALUES (?, ?, now() + ? * interval '1 day')", sha(token), user, days(role));
        return token;
    }
    static Map<String, Object> user(Db.Tx tx, String token) throws SQLException {
        return token == null ? null : tx.one("SELECT u.id, u.name, u.role, u.phone, u.active, u.farmer_id, u.pw_salt, u.pw_hash FROM sessions s JOIN users u ON u.id = s.user_id WHERE s.token_hash = ? AND s.expires > now()", sha(token));
    }
}
