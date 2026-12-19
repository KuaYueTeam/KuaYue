package cn.kycraft.kuayue.content.booking.client;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Properties;

record KynAiSettings(String endpoint, String model, String apiKey) {
    static final KynAiSettings EMPTY = new KynAiSettings("", "", "");

    KynAiSettings {
        endpoint = endpoint.strip();
        model = model.strip();
        apiKey = apiKey.strip();
    }

    static KynAiSettings read(Path path) throws IOException {
        if (!Files.exists(path)) return EMPTY;
        var values = new Properties();
        try (var input = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            values.load(input);
        }
        return new KynAiSettings(values.getProperty("endpoint", ""), values.getProperty("model", ""),
                values.getProperty("apiKey", ""));
    }

    URI validatedEndpoint() {
        if (endpoint.isEmpty() && apiKey.isEmpty()) return null;
        URI uri;
        try {
            uri = URI.create(endpoint);
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException("请输入有效的 HTTPS 接口地址。");
        }
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                || uri.getUserInfo() != null || uri.getFragment() != null) {
            throw new IllegalArgumentException("请输入有效的 HTTPS 接口地址。");
        }
        if (!apiKey.isEmpty() && model.isEmpty()) throw new IllegalArgumentException("请填写模型名称。");
        if (apiKey.codePoints().anyMatch(c -> c < 33 || c > 126)) {
            throw new IllegalArgumentException("API Key 含有无效字符。");
        }
        return uri;
    }

    void save(Path path) throws IOException {
        validatedEndpoint();
        var values = new Properties();
        values.setProperty("endpoint", endpoint);
        values.setProperty("model", model);
        if (!apiKey.isEmpty()) values.setProperty("apiKey", apiKey);
        Path folder = path.toAbsolutePath().getParent();
        Files.createDirectories(folder);
        Path temp = Files.createTempFile(folder, "kyn-ai-", ".tmp");
        try {
            try (var output = Files.newBufferedWriter(temp, StandardCharsets.UTF_8)) {
                values.store(output, "KYN local AI settings");
            }
            try {
                Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    @Override public String toString() { return "KYN AI settings"; }
}
