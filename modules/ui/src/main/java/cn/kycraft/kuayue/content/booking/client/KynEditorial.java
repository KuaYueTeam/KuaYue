package cn.kycraft.kuayue.content.booking.client;

import cn.kycraft.kuayue.content.booking.KynFeed;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.concurrent.CompletableFuture;

/** Optional client-side commentary for facts supplied by the world. */
final class KynEditorial {
    private final LinkedHashMap<String, String> editions = new LinkedHashMap<>();
    private final LinkedHashSet<String> attempted = new LinkedHashSet<>();
    private CompletableFuture<String> request;
    private String pending;
    private boolean offline;
    private long retryAt;

    String commentary(KynFeed.Entry article) {
        if (article.moderation() != null) return article.story();
        if (request != null && request.isDone()) {
            String result = request.getNow("");
            if (!result.isBlank()) {
                editions.put(pending, result);
                if (editions.size() > 48) editions.pollFirstEntry();
            } else retryAt = System.currentTimeMillis() + 60_000;
            request = null;
        }
        String id = article.id();
        if (!offline && request == null && !editions.containsKey(id) && !attempted.contains(id)
                && System.currentTimeMillis() >= retryAt) {
            attempted.add(id);
            if (attempted.size() > 48) attempted.removeFirst();
            pending = id;
            Path path = settingsPath();
            if (Files.isRegularFile(path)) request = CompletableFuture.supplyAsync(() -> generate(path, article));
            else offline = true;
        }
        return editions.getOrDefault(id, article.story());
    }

    void reload() {
        if (offline) attempted.clear();
        offline = false;
    }

    void settingsSaved() {
        if (request != null) request.cancel(false);
        request = null;
        pending = null;
        editions.clear();
        attempted.clear();
        retryAt = 0;
        offline = false;
    }

    static Path settingsPath() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("config/kuayueos2000/kyn-ai.properties");
    }

    static String prompt(KynFeed.Kind kind) {
        return switch (kind) {
            case TRAFFIC -> "写一段交通电台路况简报。导语交代列车长时间等待信号，末句可轻描淡写地调侃等候时间。";
            case RUN_OVER -> "写一段站务安全快讯。导语先写游戏内有玩家被列车撞倒，末句用一句车站广播式的安全提醒收尾。";
            case COLLISION -> "写一段铁路事故简讯。第一句交代游戏内发生列车碰撞，第二句提醒以现场调度消息为准，不推测事故原因。";
            case STATION -> "写一段地方交通新闻。先报道路网新增站点，再用一句轻松的客运提示收尾，不承诺车次或发车时间。";
            case ROUTE -> "写一段铁路路网动态。先报道本存档首次记录到两站间的直达运行，再交代固定班次尚无公告。";
            case ODDITY -> "把素材写成 2000 年代中文门户的地方奇闻。第一句直接报道最反常的一幕，接着按先发现、后查证的顺序叙述，"
                    + "用至少一个可见、可听或可数的现场细节支撑故事。最后一句用素材里的意外反转或余波收住。"
                    + "让幽默来自小事和报道语气的反差；别替读者评价，不用网络梗、浮夸形容词或『引发热议』式套话。";
            case OBITUARY -> "以服务器公告的口吻撰写庄重讣告。开头说明本服一位管理员在游戏中离世，随后致以沉痛哀悼，向其为本服所作的贡献致敬，最后用「特此讣告」收束。";
            case RECOVERY -> "以正式续报的口吻通报：先前发布讣告的本服管理员已经在游戏中复活。简洁庄重，只交代该玩家已重返服务器。";
            case PERSONNEL, ADMIN_DISCIPLINE, PLAYER_RULING, AD, POST ->
                    throw new IllegalArgumentException("This item has no AI editorial prompt");
        };
    }

    private static String generate(Path path, KynFeed.Entry article) {
        try {
            var kind = article.kind();
            var config = KynAiSettings.read(path);
            if (config.apiKey().isEmpty()) return "";
            URI endpoint = config.validatedEndpoint();
            var payload = new JsonObject();
            payload.addProperty("model", config.model());
            boolean oddity = kind == KynFeed.Kind.ODDITY;
            payload.addProperty("max_tokens", oddity ? 220 : 120);
            var messages = new JsonArray();
            var style = new JsonObject();
            style.addProperty("role", "system");
            style.addProperty("content", oddity
                    ? "你是虚构的 KYN 门户奇闻编辑。写 90 至 140 字的中文短讯正文，3 至 5 句，句子有长短变化，庄谐之间以克制为主。"
                    + "素材是虚构游戏轶事，可补无关紧要的观察细节，但须保留给定怪事和结局。不要虚构实名人物、真实媒体来源、引语或伤亡。只输出正文，无标题和 Markdown。"
                    : article.memorial()
                    ? "你是 KYN 公告编辑。写 45 至 80 字的正式中文公告，措辞极其庄严肃穆，禁用幽默。"
                    + "只写游戏内事件，不添加姓名、死因、日期、现实经历或仪式安排。只输出正文，标题另有固定格式。"
                    : "你是 KYN 游戏内铁路新闻值班编辑。写 45 至 80 字的中文正文，先给新闻导语再补简短背景。"
                    + "允许一处克制的幽默，不编造人名、地名、伤亡数字、引语、时间或消息来源。只输出一段正文，无标题、网址或 Markdown。");
            messages.add(style);
            var message = new JsonObject();
            message.addProperty("role", "user");
            message.addProperty("content", prompt(kind) + (kind == KynFeed.Kind.ODDITY ? "虚构素材：" + article.story() : ""));
            messages.add(message);
            payload.add("messages", messages);
            try (var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(6)).build()) {
                var call = HttpRequest.newBuilder(endpoint).timeout(Duration.ofSeconds(12))
                        .header("Content-Type", "application/json").header("Authorization", "Bearer " + config.apiKey())
                        .POST(HttpRequest.BodyPublishers.ofString(payload.toString())).build();
                var response = client.send(call, HttpResponse.BodyHandlers.ofInputStream());
                try (var body = response.body()) {
                    if (response.statusCode() != 200) return "";
                    var json = JsonParser.parseString(new String(body.readNBytes(24_000), StandardCharsets.UTF_8)).getAsJsonObject();
                    return KynFeed.clean(json.getAsJsonArray("choices").get(0).getAsJsonObject()
                            .getAsJsonObject("message").get("content").getAsString(), oddity ? 155 : 110);
                }
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return "";
        } catch (IOException | RuntimeException ignored) {
            return "";
        }
    }
}
