package cn.kycraft.kuayue.driving;

import cn.kycraft.kuayue.radio.RadioDispatch.Document;
import cn.kycraft.kuayue.time.RailwayClock;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Local nonvolatile recorder. Only the current LCD page crosses the GUI protocol. */
public final class CirInbox {
    private static final int LIMIT = 64, ROWS = 9, LINES = 8;
    private static final DateTimeFormatter TIME =
            RailwayClock.DISPLAY_SECOND;
    private final List<Entry> history = new ArrayList<>();
    private UUID selected;
    private int offset;

    private static final class Entry {
        Document document;
        boolean read, signed;
        long signedAt;
        int bookmark;

        Entry(Document d) {
            document = d;
        }

        String state() {
            return !read ? "未读" : signed ? "已签" : "待签";
        }
    }

    public record Display(
            int unread,
            int pending,
            String latest,
            List<String> rows,
            int start,
            int total,
            String title,
            String author,
            String station,
            String date,
            String train,
            String engine,
            String state,
            int page,
            int pages) {
        public Display {
            rows = List.copyOf(rows);
        }
    }

    boolean contains(UUID id) {
        return history.stream().anyMatch(e -> e.document.id().equals(id));
    }

    boolean store(Document doc) {
        if (contains(doc.id())) return true;
        if (history.size() >= LIMIT) {
            var replace =
                    history.reversed().stream()
                            .filter(
                                    e ->
                                            !e.document.id().equals(selected)
                                                    && (e.signed || e.document.advice()))
                            .findFirst()
                            .orElse(null);
            if (replace == null) {
                // The current page can be replaced as a last resort once a new message is accepted.
                replace = current();
                if (replace == null || !replace.signed && !replace.document.advice()) return false;
                close();
            }
            history.remove(replace);
        }
        history.addFirst(new Entry(doc));
        return true;
    }

    int latestType(boolean unread) {
        for (var entry : history)
            if (!unread || !entry.read) return entry.document.advice() ? 3 : 0;
        return -1;
    }

    int latestIndex(int type, boolean unread) {
        int index = 0;
        for (var entry : list(type)) {
            if (!unread || !entry.read) return index;
            index++;
        }
        return -1;
    }

    private Entry current() {
        if (selected != null)
            for (var row : history) if (selected.equals(row.document.id())) return row;
        return null;
    }

    private List<Entry> list(int type) {
        if (type != 0 && type != 3) return List.of();
        return history.stream().filter(e -> e.document.advice() == (type == 3)).toList();
    }

    int move(int type, int index) {
        return Math.clamp(index, 0, Math.max(0, list(type).size() - 1));
    }

    boolean open(int type, int index) {
        var entries = list(type);
        if (index < 0 || index >= entries.size()) return false;
        var row = entries.get(index);
        row.read = true;
        selected = row.document.id();
        offset = row.bookmark;
        return true;
    }

    void close() {
        selected = null;
        offset = 0;
    }

    static List<String> lines(String text) {
        var result = new ArrayList<String>();
        for (var paragraph : text.replace("\r", "").split("\n", -1)) {
            if (paragraph.isEmpty()) result.add("");
            for (int start = 0; start < paragraph.length(); ) {
                int end = Math.min(start + 19, paragraph.length());
                if (end < paragraph.length()
                        && Character.isHighSurrogate(paragraph.charAt(end - 1))) end--;
                result.add(paragraph.substring(start, end));
                start = end;
            }
        }
        return result;
    }

    private static List<String> body(Entry e) {
        var lines = lines(e.document.body());
        lines.add("");
        lines.add("接收时间: " + TIME.format(Instant.ofEpochMilli(e.document.issued())));
        lines.add("接收地点: ----");
        if (e.signed) {
            lines.add("签收时间: " + TIME.format(Instant.ofEpochMilli(e.signedAt)));
            lines.add("签收地点: ----");
        }
        return lines;
    }

    void turn(int delta) {
        var e = current();
        if (e != null) e.bookmark = offset = Math.clamp(offset + delta, 0, (body(e).size() - 1) / LINES);
    }

    String context() {
        return selected + "/" + offset + "/" + isSigned();
    }

    boolean isSigned() {
        var e = current();
        return e != null && e.signed;
    }

    Document signable() {
        var e = current();
        return e != null && e.read && !e.signed && (offset + 1) * LINES >= body(e).size()
                ? e.document
                : null;
    }

    void signed() {
        var e = current();
        if (e != null) {
            e.signed = true;
            e.signedAt = RailwayClock.millis();
        }
    }

    Display display(CirSession.Page page, int type, int focus) {
        int unread = 0, pending = 0;
        String latest = "";
        for (var e : history) {
            if (!e.read) unread++;
            if (!e.signed) pending++;
            if (latest.isEmpty() && !e.signed)
                latest = e.document.train() + " " + label(e.document) + " " + e.state();
        }
        var rows = new ArrayList<String>();
        int start = 0, total = 0;
        if (page == CirSession.Page.RECORDS) {
            var entries = list(type);
            start = focus / ROWS * ROWS;
            total = entries.size();
            for (int i = start; i < Math.min(total, start + ROWS); i++) {
                var e = entries.get(i);
                var d = e.document;
                rows.add(
                        e.state()
                                + " "
                                + TIME.format(Instant.ofEpochMilli(d.issued()))
                                + " "
                                + d.train()
                                + " "
                                + label(d));
            }
        }
        var e = current();
        if (page == CirSession.Page.DOCUMENT && e != null) {
            var d = e.document;
            var lines = body(e);
            int index = Math.min(offset, (lines.size() - 1) / LINES);
            return new Display(
                    unread,
                    pending,
                    latest,
                    lines.subList(index * LINES, Math.min(lines.size(), (index + 1) * LINES)),
                    0,
                    0,
                    d.advice() ? "--" : Integer.toString(d.number()),
                    d.dispatcher().isBlank() ? d.operator() : d.dispatcher(),
                    "G" + d.origin(),
                    TIME.format(Instant.ofEpochMilli(d.issued())),
                    d.train(),
                    d.engine(),
                    e.state(),
                    index + 1,
                    (lines.size() + LINES - 1) / LINES);
        }
        return new Display(
                unread, pending, latest, rows, start, total, "", "", "", "", "", "", "", 0, 0);
    }

    private static String label(Document d) {
        return d.advice() ? "进路预告" : "第" + d.number() + "号";
    }
}
