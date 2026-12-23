package cn.kycraft.kuayue.content.booking.client;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.Properties;

/** Local KuaYueOS accounts. They are separate from Minecraft account authentication. */
final class KuaYueOsAccounts {
    static final int MAX_PASSWORD_LENGTH = 64;
    private static final SecureRandom RANDOM = new SecureRandom();
    private final Path file;
    private final Properties accounts = new Properties();

    KuaYueOsAccounts(Path file) throws IOException {
        this.file = file;
        if (Files.exists(file)) {
            try (var input = Files.newInputStream(file)) {
                accounts.load(input);
            }
        }
    }

    List<String> names() {
        return accounts.stringPropertyNames().stream().sorted(Comparator.naturalOrder()).toList();
    }

    boolean contains(String name) {
        return accounts.containsKey(name);
    }

    void create(String name, char[] password) throws IOException {
        if (contains(name)) throw new IllegalArgumentException("用户名已存在");
        byte[] salt = new byte[16];
        RANDOM.nextBytes(salt);
        var base64 = Base64.getEncoder();
        String value = base64.encodeToString(salt) + ":" + base64.encodeToString(derive(password, salt));
        Files.createDirectories(file.getParent());
        Properties updated = new Properties();
        updated.putAll(accounts);
        updated.setProperty(name, value);
        Path temporary = Files.createTempFile(file.getParent(), "accounts-", ".tmp");
        try {
            try (var output = Files.newOutputStream(temporary)) {
                updated.store(output, "KuaYueOS2000 local accounts");
            }
            try {
                Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            }
            accounts.setProperty(name, value);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    boolean verify(String name, char[] password) {
        String account = accounts.getProperty(name);
        if (account == null) return false;
        String[] parts = account.split(":", 2);
        if (parts.length != 2) return false;
        try {
            var base64 = Base64.getDecoder();
            return MessageDigest.isEqual(base64.decode(parts[1]), derive(password, base64.decode(parts[0])));
        } catch (IllegalArgumentException invalidRecord) {
            return false;
        }
    }

    private static byte[] derive(char[] password, byte[] salt) {
        var spec = new PBEKeySpec(password, salt, 120_000, 256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Cannot derive KuaYueOS password hash", e);
        } finally {
            spec.clearPassword();
        }
    }
}
