package cn.kycraft.kuayue.client.ui;

import java.util.*;
import java.util.function.Function;

/** Query and viewport changes preserve the selected identity until an explicit selection. */
public final class ReferenceSelection<T> {
    private final Function<T, String> identity, label;
    private final int pageSize;
    private List<T> candidates = List.of();
    private String selected = "", query = "";
    private int offset;

    public ReferenceSelection(
            Function<T, String> identity, Function<T, String> label, int pageSize) {
        if (pageSize < 1) throw new IllegalArgumentException();
        this.identity = identity;
        this.label = label;
        this.pageSize = pageSize;
    }

    public void candidates(List<T> values) {
        candidates = List.copyOf(values);
    }

    public void select(String id) {
        selected = Objects.requireNonNull(id);
    }

    public String selected() {
        return selected;
    }

    public Optional<T> selection() {
        return candidates.stream().filter(v -> identity.apply(v).equals(selected)).findFirst();
    }

    public void query(String text) {
        String next = text.strip().toLowerCase(Locale.ROOT);
        if (!query.equals(next)) {
            query = next;
            offset = 0;
        }
    }

    public void scroll(int delta) {
        offset += delta;
    }

    public List<T> visible() {
        var matches =
                candidates.stream()
                        .filter(v -> label.apply(v).toLowerCase(Locale.ROOT).contains(query))
                        .toList();
        offset = Math.clamp(offset, 0, Math.max(0, matches.size() - pageSize));
        return matches.subList(offset, Math.min(matches.size(), offset + pageSize));
    }
}
