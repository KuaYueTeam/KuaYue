package cn.kycraft.kuayue.interlocking.design;

import java.util.*;

/** Only authored placement and local end choices persist. The far end is never stored. */
public final class StationBus {
    public String name;
    public final Map<String, List<String>> bundles = new LinkedHashMap<>();
    public final Map<String, Mount> children = new LinkedHashMap<>();

    public static final class Mount {
        public String host, site;

        /** Non-empty when installed inline on a branch or at a boundary. */
        public String leg = "";

        public final Map<String, String> mapping = new LinkedHashMap<>();

        public Mount(String host, String site) {
            this.host = host;
            this.site = site;
        }

        public Mount copy() {
            var m = new Mount(host, site);
            m.leg = leg;
            m.mapping.putAll(mapping);
            return m;
        }

        public String terminal(String direction) {
            for (var e : mapping.entrySet()) if (e.getValue().equals(direction)) return e.getKey();
            return null;
        }

        public void bind(String terminal, String leg) {
            String other = terminal(leg), old = mapping.remove(terminal);
            if (other != null && !other.equals(terminal)) {
                mapping.remove(other);
                if (old != null) mapping.put(other, old);
            }
            if (!leg.isEmpty()) mapping.put(terminal, leg);
        }
    }

    public StationBus(String title) {
        name = CircuitBoard.name(title);
    }

    public StationBus copy() {
        var b = new StationBus(name);
        bundles.forEach((k, v) -> b.bundles.put(k, List.copyOf(v)));
        children.forEach((k, v) -> b.children.put(k, v.copy()));
        return b;
    }

    public void bundle(String title, List<String> fields) {
        if (fields.isEmpty()
                || bundles.putIfAbsent(CircuitBoard.name(title), List.copyOf(fields)) != null)
            throw new IllegalArgumentException("线束名称重复或字段为空");
    }

    public void reorder(String moving, String target) {
        if (moving.equals(target)) return;
        var ids = new ArrayList<>(children.keySet());
        int to = ids.indexOf(target);
        ids.remove(moving);
        ids.add(to, moving);
        var snapshot = new LinkedHashMap<>(children);
        children.clear();
        ids.forEach(id -> children.put(id, snapshot.get(id)));
    }

    public void move(String id, int delta) {
        var item = children.get(id);
        var list = new ArrayList<>(children.keySet());
        int from = list.indexOf(id);
        for (int i = from + delta; i >= 0 && i < list.size(); i += delta) {
            var other = children.get(list.get(i));
            if (!item.site.equals(other.site) || !item.leg.equals(other.leg)) continue;
            Collections.swap(list, i, from);
            var snapshot = new LinkedHashMap<>(children);
            children.clear();
            list.forEach(k -> children.put(k, snapshot.get(k)));
            return;
        }
    }
}
