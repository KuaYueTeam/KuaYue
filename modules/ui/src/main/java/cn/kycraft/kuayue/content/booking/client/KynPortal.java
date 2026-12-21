package cn.kycraft.kuayue.content.booking.client;

import cn.kycraft.kuayue.time.RailwayClock;

import cn.kycraft.kuayue.content.booking.KynFeed;
import cn.kycraft.kuayue.content.booking.KynNetwork;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.function.Consumer;

final class KynPortal {
    static final String HOME = "kyos://kyn";
    private static final String NEWS = HOME + "/news", ADS = HOME + "/ads", GUIDE = HOME + "/guide";
    private static final String POSTS = HOME + "/posts";
    private static final String AI = HOME + "/ai";
    private static final int INK = 0xFF133755, BLUE = 0xFF315D81, PALE = 0xFFFFF4C9, LINK = 0xFF114C79;
    private static final int COMMUNITY_PAGE = 2;
    private static final String[] NAV_LABELS = {"首页", "铁路新闻", "分类广告", "网络售票", "使用帮助", "AI 设置"};
    private static final String[] NAV_TARGETS = {HOME, NEWS, ADS, KuaYueLocalPages.TICKETS, GUIDE, AI};
    private final KynEditorial editorial = new KynEditorial();
    private final KynPortrait portraits = new KynPortrait();
    private final KynArticleView articleView = new KynArticleView(portraits);
    private static final class Community {
        final int limit;
        final KuaYueTextField draft;
        List<KynFeed.Entry> entries = List.of();
        String status = "";

        Community(int limit) {
            this.limit = limit;
            draft = new KuaYueTextField(limit);
        }

        void clear() {
            draft.set("");
            entries = List.of();
            status = "";
        }

        int lastPage() { return Math.max(0, (entries.size() - 1) / COMMUNITY_PAGE); }
    }

    private final Community ads = new Community(105), posts = new Community(120);
    private final Consumer<String> navigate;
    private final KynAiForm aiForm;
    private Connection connection;
    private CompoundTag lastData;
    private String address = HOME;
    private long nextRefresh;
    private long sendingUntil;
    private Community sending;
    private String submitted = "";
    private boolean editing;
    private int page;
    private List<KynFeed.Entry> news = List.of(), mourning = List.of();

    KynPortal(Consumer<String> navigate) {
        this.navigate = navigate;
        aiForm = new KynAiForm(KynEditorial::settingsPath, editorial::settingsSaved, () -> navigate.accept(HOME));
    }

    static boolean handles(String address) {
        if (address == null) return false;
        return HOME.equals(address) || "kyos://home".equals(address) || NEWS.equals(address)
                || ADS.equals(address) || POSTS.equals(address) || GUIDE.equals(address) || AI.equals(address)
                || address.startsWith(NEWS + "/");
    }

    static String title(String address) {
        if (ADS.equals(address)) return "KYN 分类广告";
        if (POSTS.equals(address)) return "KYN 玩家发帖区";
        if (GUIDE.equals(address)) return "KYN 使用帮助";
        if (AI.equals(address)) return "KYN AI 设置";
        if (NEWS.equals(address) || address.startsWith(NEWS + "/")) return "KYN 铁路新闻";
        return "KYN";
    }

    void open(String address) {
        this.address = address;
        editing = false;
        page = 0;
        articleView.reset();
        nextRefresh = 0;
        editorial.reload();
        if (AI.equals(address)) aiForm.open();
        else aiForm.clear();
    }

    private void refresh() {
        var listener = Minecraft.getInstance().getConnection();
        var current = listener == null ? null : listener.getConnection();
        if (current != connection) {
            connection = current;
            news = mourning = List.of();
            ads.clear();
            posts.clear();
            portraits.clear();
            lastData = null;
            nextRefresh = sendingUntil = 0;
            sending = null;
            submitted = "";
        }
        if (!connected()) return;
        var update = KynNetwork.snapshot(connection);
        if (update != null && update != lastData) {
            lastData = update;
            news = KynFeed.read(update, "news");
            ads.entries = KynFeed.read(update, "ads");
            posts.entries = KynFeed.read(update, "posts");
            mourning = KynFeed.read(update, "mourning");
            var visible = community();
            page = Math.min(page, visible == null ? Math.max(0, (news.size() - 2) / 3) : visible.lastPage());
            var receipt = update.getString("status");
            if (!receipt.isEmpty()) {
                var target = update.getBoolean("postReceipt") ? posts : ads;
                target.status = receipt;
                if (sending == target) {
                    if (update.getBoolean("published") || "广告已发布。".equals(receipt)) {
                        if (target.draft.value().equals(submitted)) target.draft.set("");
                        if (visible == target) page = 0;
                    }
                    sending = null;
                    sendingUntil = 0;
                    submitted = "";
                }
            }
        }
        long now = System.currentTimeMillis();
        if (sending != null && now >= sendingUntil) {
            sending.status = "暂未收到服务器回复。";
            sending = null;
            sendingUntil = 0;
            submitted = "";
        }
        if (sending == null && now >= nextRefresh) {
            PacketDistributor.sendToServer(new KynNetwork.Request(""));
            nextRefresh = now + 8000;
        }
    }

    private boolean connected() {
        var listener = Minecraft.getInstance().getConnection();
        return connection != null && listener != null
                && listener.getConnection() == connection
                && NetworkRegistry.hasChannel(listener, KynNetwork.Request.TYPE.id());
    }

    private Community community() {
        if (ADS.equals(address)) return ads;
        return POSTS.equals(address) ? posts : null;
    }

    private boolean canPublish(Community board) {
        return sending == null && connected() && (board == ads || NetworkRegistry.hasChannel(
                Minecraft.getInstance().getConnection(), KynNetwork.PostRequest.TYPE.id()));
    }

    void paint(GuiGraphics g, Font font, boolean focused) {
        refresh();
        TrsSkin.rect(g, 10, 85, 460, 243, TrsSkin.WHITE);
        TrsSkin.rect(g, 10, 85, 460, 3, tone(BLUE));
        TrsSkin.text(g, font, "◆ KYN", 18, 96, tone(INK));
        TrsSkin.text(g, font, mourning.isEmpty() ? "跨越铁路新闻与分类广告" : "谨致哀悼", 83, 96, tone(INK));
        var today = RailwayClock.date();
        TrsSkin.textRight(g, font, today.getMonthValue() + " 月 " + today.getDayOfMonth() + " 日",
                461, 96, tone(INK));
        TrsSkin.rect(g, 10, 113, 460, 15, tone(BLUE));
        for (int i = 0; i < NAV_LABELS.length; i++) {
            int x = 15 + i * 66;
            TrsSkin.textIn(g, font, NAV_LABELS[i], x + 4, 113, 15, TrsSkin.WHITE);
            TrsSkin.vline(g, x + 64, 116, 9, tone(0xFF90ABBE));
        }
        var currentArticle = currentArticle();
        if (isFullArticle(currentArticle)) {
            articleView.paint(g, font, currentArticle);
            band(g, font, "KYN  /  " + (connected() ? "当前世界" : "离线"), 10, 312, 460);
            return;
        }
        TrsSkin.rect(g, 11, 131, 79, 180, tone(PALE));
        TrsSkin.rect(g, 367, 131, 102, 180, tone(0xFFE7F2DA));
        band(g, font, "站内索引", 11, 131, 79);
        band(g, font, "分类广告", 367, 131, 102);
        link(g, font, "门户首页", 17, 151);
        link(g, font, "铁路快报", 17, 172);
        link(g, font, "玩家卖车", 17, 193);
        link(g, font, "网络售票", 17, 214);
        link(g, font, "使用帮助", 17, 235);
        link(g, font, "AI 设置", 17, 256);
        link(g, font, "查看 / 发布广告", 373, 151);
        for (int i = 0; i < Math.min(2, ads.entries.size()); i++) {
            lines(g, font, ads.entries.get(i).text(), 373, 173 + i * 27, 90, 2);
        }
        if (ads.entries.isEmpty()) lines(g, font, "暂无玩家广告。", 373, 175, 90, 2);
        band(g, font, "玩家发帖区", 367, 231, 102);
        link(g, font, "查看 / 发布帖子", 373, 252);
        lines(g, font, posts.entries.isEmpty() ? "暂无玩家帖子。" : posts.entries.getFirst().text(),
                373, 273, 90, 3);
        TrsSkin.vline(g, 91, 131, 180, tone(0xFFB5C4CE));
        TrsSkin.vline(g, 365, 131, 180, tone(0xFFB5C4CE));
        var board = community();
        if (board != null) paintCommunity(g, font, focused, board);
        else if (GUIDE.equals(address)) paintGuide(g, font);
        else if (AI.equals(address)) {
            band(g, font, "本机 AI 设置", 94, 131, 269);
            aiForm.paint(g, font, focused, !mourning.isEmpty());
        }
        else if (address.startsWith(NEWS + "/")) paintArticle(g, font, currentArticle);
        else if (mourningHome()) paintMourningHome(g, font);
        else paintNews(g, font);
        band(g, font, "KYN  /  " + (connected() ? "当前世界" : "离线"), 10, 312, 460);
    }

    private void paintNews(GuiGraphics g, Font font) {
        band(g, font, "铁路新闻", 94, 131, 269);
        if (news.isEmpty()) {
            photo(g, 1, 101, 157, 115, 72);
            lines(g, font, "本期暂无铁路事件。", 222, 158, 134, 2);
            lines(g, font, "游戏世界的列车事故、信号等待和新增车站会在这里播报。", 222, 182, 134, 5);
            return;
        }
        var lead = news.getFirst();
        if (lead.memorial()) {
            memorial(g, font, lead, 150, 77, 3);
        } else if (lead.moderation() != null) {
            band(g, font, lead.kind().headline, 101, 153, 254);
            link(g, font, font.plainSubstrByWidth(lead.headline(), 248), 101, 173);
            lines(g, font, lead.story(), 101, 192, 249, 3);
        } else {
            photo(g, lead.kind().photo, 101, 154, 102, 62);
            link(g, font, font.plainSubstrByWidth(lead.headline(), 145), 210, 156);
            lines(g, font, editorial.commentary(lead), 210, 173, 145, 4);
            TrsSkin.text(g, font, lead.kind() == KynFeed.Kind.ODDITY ? "虚构奇闻 · 资料配图" : "资料配图",
                    101, 219, TrsSkin.SILVER_DARKER);
        }
        band(g, font, "近期消息", 94, 234, 269);
        int rows = newsRows();
        for (int i = 0; i < rows; i++) {
            var item = news.get(i + 1 + page * 3);
            String prefix = item.kind() == KynFeed.Kind.ODDITY ? "［虚构］"
                    : item.kind() == KynFeed.Kind.OBITUARY ? "［讣告］" : item.kind() == KynFeed.Kind.RECOVERY ? "［续报］"
                    : item.moderation() != null ? "［" + item.kind().headline + "］" : "";
            String title = prefix + item.headline() + (item.detail().isEmpty() ? "" : "  " + item.detail());
            link(g, font, font.plainSubstrByWidth(title, 249), 101, 252 + i * 14);
        }
        if (news.size() > 4) {
            if (page > 0) link(g, font, "上一页", 235, 297);
            if (1 + (page + 1) * 3 < news.size()) link(g, font, "下一页", 299, 297);
        }
    }

    private int newsRows() { return Math.max(0, Math.min(3, news.size() - 1 - page * 3)); }

    private KynFeed.Entry currentArticle() {
        if (!address.startsWith(NEWS + "/")) return null;
        String id = address.substring(NEWS.length() + 1);
        return java.util.stream.Stream.concat(mourning.stream(), news.stream())
                .filter(item -> item.id().equals(id)).findFirst().orElse(null);
    }

    private static boolean isFullArticle(KynFeed.Entry article) {
        return article != null && article.fullArticle();
    }

    private boolean mourningHome() {
        return !mourning.isEmpty() && (HOME.equals(address) || "kyos://home".equals(address));
    }

    private void paintMourningHome(GuiGraphics g, Font font) {
        band(g, font, "KYN 讣告", 94, 131, 269);
        memorial(g, font, mourning.getFirst(), 153, 112, 5);
        link(g, font, "查看讣告", 108, 272);
        if (mourning.size() > 1) link(g, font, "其他讣告", 108, 292);
    }

    private void paintArticle(GuiGraphics g, Font font, KynFeed.Entry article) {
        band(g, font, "铁路快报", 94, 131, 269);
        if (article == null) {
            lines(g, font, "这条消息当前不可用。", 101, 156, 250, 2);
            return;
        }
        link(g, font, "返回新闻", 101, 152);
        if (article.memorial()) {
            memorial(g, font, article, 172, 127, 7);
            return;
        }
        TrsSkin.text(g, font, article.headline(), 101, 174, tone(INK));
        photo(g, article.kind().photo, 101, 193, 105, 65);
        TrsSkin.text(g, font, article.kind() == KynFeed.Kind.ODDITY ? "虚构奇闻 · 资料配图" : "资料配图",
                101, 263, TrsSkin.SILVER_DARKER);
        if (article.kind() == KynFeed.Kind.ODDITY) lines(g, font, editorial.commentary(article), 214, 193, 141, 10);
        else {
            lines(g, font, article.detail(), 214, 193, 141, 2);
            lines(g, font, editorial.commentary(article), 214, 221, 141, 6);
        }
    }

    private void memorial(GuiGraphics g, Font font, KynFeed.Entry notice, int y, int height, int lines) {
        TrsSkin.rect(g, 100, y, 256, height, 0xFFEAEAEA);
        TrsSkin.outline(g, 100, y, 256, height, TrsSkin.BLACK);
        TrsSkin.rect(g, 100, y, 256, 14, 0xFF292929);
        String label = notice.kind() == KynFeed.Kind.RECOVERY ? "复归通报"
                : notice.deaths() > 1 ? "游戏内讣告 · 连续追踪" : "游戏内讣告";
        TrsSkin.textInCentered(g, font, label, 228, y, 14, TrsSkin.WHITE);
        TrsSkin.textCentered(g, font, font.plainSubstrByWidth(notice.headline(), 238), 228, y + 20, TrsSkin.BLACK);
        int bodyX = 110;
        if (notice.subject() != null) {
            portraits.paint(g, notice.subject(), 111, y + 36, height < 90 ? 32 : 48);
            bodyX = height < 90 ? 151 : 166;
        }
        int bodyY = y + 35;
        if (notice.deaths() > 1) {
            TrsSkin.text(g, font, "本次追踪累计 " + notice.deaths() + " 次", bodyX, bodyY, TrsSkin.BLACK);
            bodyY += 12;
            if (height < 90) lines--;
        }
        lines(g, font, editorial.commentary(notice), bodyX, bodyY, 346 - bodyX, lines);
    }

    private void paintCommunity(GuiGraphics g, Font font, boolean focused, Community board) {
        boolean isPost = board == posts;
        band(g, font, isPost ? "玩家发帖区" : "本世界的玩家广告", 94, 131, 269);
        board.draft.paint(g, font, 101, 152, 201, 18, editing && focused, !mourning.isEmpty());
        TrsSkin.button(g, font, "发布", 308, 152, 47, 18, canPublish(board), false);
        String hint = isPost ? "输入帖子内容，最多 120 字。" : "填写车辆、价格和联系方式。";
        lines(g, font, board.status.isEmpty() ? (canPublish(board) || sending != null ? hint : "进入支持此功能的世界后可发布。") : board.status,
                101, 176, 252, 1);
        for (int i = 0; i < COMMUNITY_PAGE && page * COMMUNITY_PAGE + i < board.entries.size(); i++) {
            int y = 193 + i * 48;
            TrsSkin.rect(g, 99, y - 1, 258, 46, tone(i % 2 == 0 ? 0xFFF0F5F7 : TrsSkin.WHITE));
            lines(g, font, board.entries.get(page * COMMUNITY_PAGE + i).text(), 103, y, 248, 5, 9);
        }
        if (page > 0) link(g, font, "上一页", 101, 297);
        if (page < board.lastPage()) link(g, font, "下一页", 173, 297);
        link(g, font, isPost ? "返回分类广告" : "玩家发帖区", 241, 297);
    }

    private void paintGuide(GuiGraphics g, Font font) {
        band(g, font, "使用帮助", 94, 131, 269);
        lines(g, font, "铁路新闻和讣告记录游戏内事件。标注「虚构」的是门户奇闻，广告由玩家发布。", 101, 156, 252, 3);
        link(g, font, "打开 AI 设置", 101, 202);
        lines(g, font, "填写完整的 HTTPS 聊天补全地址、模型名和 API Key。设置保存在本机。留空密钥时使用内置新闻正文。", 101, 223, 252, 5);
    }

    void click(Font font, float x, float y) {
        editing = false;
        var board = community();
        if (y >= 113 && y < 129 && x >= 15 && x < 15 + NAV_TARGETS.length * 66) {
            navigate.accept(NAV_TARGETS[(int) ((x - 15) / 66)]);
        } else if (isFullArticle(currentArticle())) {
            articleView.click(x, y, () -> navigate.accept(NEWS));
        } else if (x < 90 || x >= 367) {
            if (x >= 367 && y >= 147 && y < 168) navigate.accept(ADS);
            if (x >= 367 && y >= 247 && y < 270) navigate.accept(POSTS);
            if (x < 90 && y >= 147 && y < 147 + NAV_TARGETS.length * 21) {
                navigate.accept(NAV_TARGETS[(int) (y - 147) / 21]);
            }
        } else if (AI.equals(address)) {
            aiForm.click(font, x, y);
        } else if (GUIDE.equals(address)) {
            if (x >= 101 && x < 177 && y >= 200 && y < 215) navigate.accept(AI);
        } else if (board != null) {
            if (y >= 152 && y < 170) {
                if (x >= 101 && x < 302) {
                    editing = true;
                    board.draft.click(font, x - 105, 193);
                } else if (x >= 308 && x < 355) publish(board);
            } else if (y >= 293 && y < 311) {
                if (x < 160) page = Math.max(0, page - 1);
                else if (x < 230) page = Math.min(board.lastPage(), page + 1);
                else if (x >= 241 && x < 313) navigate.accept(board == posts ? ADS : POSTS);
            }
        } else if (address.startsWith(NEWS + "/")) {
            if (y >= 148 && y < 168) navigate.accept(NEWS);
        } else if (mourningHome()) {
            if (y >= 152 && y < 283) navigate.accept(NEWS + "/" + mourning.getFirst().id());
            else if (y >= 287 && y < 311 && mourning.size() > 1) navigate.accept(NEWS);
        } else if (!news.isEmpty()) {
            if (y >= 151 && y < 231) openArticle(0);
            else if (y >= 249 && y < 291) {
                int row = (int) (y - 249) / 14;
                if (row < newsRows()) openArticle(1 + page * 3 + row);
            } else if (y >= 293 && y < 311) {
                if (x >= 235 && x < 297) page = Math.max(0, page - 1);
                else if (x >= 299 && 1 + (page + 1) * 3 < news.size()) page++;
            }
        }
    }

    private void openArticle(int index) { navigate.accept(NEWS + "/" + news.get(index).id()); }

    boolean key(Minecraft minecraft, int key, int mods, boolean enter) {
        if (AI.equals(address)) return aiForm.key(minecraft, key, mods, enter);
        if (isFullArticle(currentArticle())) return articleView.key(key);
        var board = community();
        if (board == null || !editing) return false;
        if (enter) publish(board);
        else if (key == GLFW.GLFW_KEY_ESCAPE) editing = false;
        else return board.draft.keyPressed(minecraft, key, mods);
        return true;
    }

    void type(char c) {
        if (AI.equals(address)) aiForm.type(c);
        else if (editing && community() != null) community().draft.insert(String.valueOf(c));
    }

    void scroll(int step) {
        if (isFullArticle(currentArticle())) articleView.scroll(step);
        else if (community() != null) page = Math.clamp(page + step, 0, community().lastPage());
        else if (HOME.equals(address) || "kyos://home".equals(address) || NEWS.equals(address)) {
            page = Math.clamp(page + step, 0, Math.max(0, (news.size() - 2) / 3));
        }
    }

    private void publish(Community board) {
        if (!canPublish(board)) return;
        String text = KynFeed.clean(board.draft.value(), board.limit);
        if (text.isEmpty()) {
            board.status = board == posts ? "请输入帖子内容。" : "请输入广告内容。";
            return;
        }
        PacketDistributor.sendToServer(board == posts ? new KynNetwork.PostRequest(text) : new KynNetwork.Request(text));
        sending = board;
        submitted = board.draft.value();
        sendingUntil = System.currentTimeMillis() + 10_000;
        board.status = "正在发布…";
    }

    private void photo(GuiGraphics g, int index, int x, int y, int width, int height) {
        var texture = ResourceLocation.fromNamespaceAndPath("kuayue", "textures/gui/booking/wallpapers/" + index + ".png");
        int textureWidth = index == 2 ? 1280 : index == 4 ? 1850 : 1728;
        int textureHeight = index == 2 ? 800 : 1080;
        int crop = Math.min(textureHeight, textureWidth * height / width);
        if (!mourning.isEmpty()) {
            portraits.paintIllustration(g, texture, x, y, width, height, crop / (float) textureHeight);
            return;
        }
        g.blit(texture, x, y, width, height, 0, (textureHeight - crop) / 2f, textureWidth, crop, textureWidth, textureHeight);
        TrsSkin.outline(g, x, y, width, height, INK);
    }

    private void band(GuiGraphics g, Font font, String text, int x, int y, int width) {
        TrsSkin.rect(g, x, y, width, 15, tone(BLUE));
        TrsSkin.textIn(g, font, text, x + 6, y, 15, TrsSkin.WHITE);
    }

    private void link(GuiGraphics g, Font font, String text, int x, int y) {
        TrsSkin.text(g, font, text, x, y, tone(LINK));
        TrsSkin.hline(g, x, y + 8, font.width(text), tone(LINK));
    }

    private void lines(GuiGraphics g, Font font, String text, int x, int y, int width, int max) {
        lines(g, font, text, x, y, width, max, 11);
    }

    private void lines(GuiGraphics g, Font font, String text, int x, int y, int width, int max, int step) {
        var lines = font.split(net.minecraft.network.chat.Component.literal(text), width);
        for (int i = 0; i < Math.min(max, lines.size()); i++) g.drawString(font, lines.get(i), x, y + i * step, tone(INK), false);
    }

    private int tone(int argb) {
        if (mourning.isEmpty()) return argb;
        int gray = (299 * (argb >>> 16 & 255) + 587 * (argb >>> 8 & 255) + 114 * (argb & 255)) / 1000;
        return (argb & 0xFF000000) | gray * 0x010101;
    }
}
