package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.plan.Td5Layout;

import static cn.kycraft.kuayue.interlocking.plan.Td5Layout.*;

import java.util.*;

/** A pen stroke stays out of the document until it has a non-empty path and is committed. */
final class BandStroke {
    private final String existing;
    private final List<XY> path = new ArrayList<>();
    private final Deque<XY> redo = new ArrayDeque<>();

    BandStroke(Td5Layout board, String selected) {
        var el = board.elements().get(selected);
        existing = el != null && el.role() == Role.BAND ? selected : "";
    }

    List<XY> points() {
        return Collections.unmodifiableList(path);
    }

    static XY target(Td5Layout board, XY p, boolean free) {
        XY q = free ? p : new XY(Math.round(p.x() * 4) / 4d, Math.round(p.y() * 4) / 4d);
        return q.x() < 0 || q.y() < 0 || q.x() > board.columns() || q.y() > board.rows() ? null : q;
    }

    void append(XY p) {
        if (p == null || !path.isEmpty() && path.getLast().equals(p)) return;
        path.add(p);
        redo.clear();
    }

    void step(boolean forward) {
        if (forward) {
            if (!redo.isEmpty()) path.add(redo.pop());
        } else if (!path.isEmpty()) redo.push(path.removeLast());
    }

    String apply(Td5Layout board) {
        if (path.size() < 2) throw new IllegalStateException("光带至少需要两个点");
        String id = existing;
        if (existing.isEmpty()) {
            var names = new HashSet<String>();
            board.elements().values().forEach(e -> names.add(e.name()));
            int i = 1;
            while (names.contains("光带" + i)) i++;
            id = board.bandId(UUID.randomUUID().toString());
            board.elements().put(id, new Element("光带" + i, Role.BAND, "manual"));
        }
        board.strips().add(new Strip(id, "", path));
        return id;
    }
}
