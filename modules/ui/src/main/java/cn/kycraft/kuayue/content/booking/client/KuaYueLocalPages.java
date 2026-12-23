package cn.kycraft.kuayue.content.booking.client;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/** Registration API for the in-game browser. Page content is plain text with local links. */
public final class KuaYueLocalPages {
    static final String HOME = KynPortal.HOME;
    static final String TICKETS = "kyos://tickets";
    static final String TICKET_RESULTS = TICKETS + "/results/";
    private static final String HELP = "kyos://help";
    private static final Map<String, Page> PAGES = new ConcurrentHashMap<>();

    public record Link(String label, String address) {
        public Link {
            Objects.requireNonNull(label, "label");
            address = requireLocal(address);
        }
    }

    public record Page(String title, List<String> paragraphs, List<Link> links) {
        public Page {
            Objects.requireNonNull(title, "title");
            paragraphs = List.copyOf(paragraphs);
            links = List.copyOf(links);
        }
    }

    static {
        register(HOME, new Page("KYN", List.of("跨越铁路新闻与分类广告。"),
                List.of(new Link("网络售票", TICKETS), new Link("浏览器帮助", HELP))));
        register(TICKETS, new Page("网络售票", List.of(), List.of()));
        register(HELP, new Page("浏览器帮助", List.of("地址栏接受 kyos:// 开头的站内地址。",
                "可用 Ctrl+L 转到地址栏，Alt+左方向键或右方向键浏览历史记录。"),
                List.of(new Link("返回主页", HOME))));
    }

    private KuaYueLocalPages() { }

    public static void register(String address, Page page) {
        String local = requireLocal(address);
        if (PAGES.putIfAbsent(local, Objects.requireNonNull(page, "page")) != null) {
            throw new IllegalArgumentException("Duplicate local page: " + local);
        }
    }

    static String normalize(String input) {
        String address = input.strip().toLowerCase(Locale.ROOT);
        return address.matches("kyos://[a-z0-9][a-z0-9_/-]{0,120}") ? address : null;
    }

    private static String requireLocal(String input) {
        String address = normalize(input);
        if (address == null) throw new IllegalArgumentException("Expected a kyos:// address");
        return address;
    }

    static boolean isTicketPage(String address) {
        return TICKETS.equals(address) || address != null && address.startsWith(TICKET_RESULTS);
    }

    static Page lookup(String address) {
        if (address == null) return new Page("无法打开此地址", List.of("这个浏览器只支持 kyos:// 站内页面。"),
                List.of(new Link("返回主页", HOME)));
        if (KynPortal.handles(address) && !HOME.equals(address)) {
            return new Page(KynPortal.title(address), List.of(), List.of(new Link("KYN 首页", HOME)));
        }
        if (address.startsWith(TICKET_RESULTS)) return new Page("车票查询结果", List.of(), List.of());
        return PAGES.getOrDefault(address, new Page("未找到站内页面", List.of("请检查地址，或返回主页。"),
                List.of(new Link("返回主页", HOME))));
    }
}
