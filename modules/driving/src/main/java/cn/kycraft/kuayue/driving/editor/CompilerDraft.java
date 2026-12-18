package cn.kycraft.kuayue.driving.editor;

import java.math.BigDecimal;
import java.util.ArrayDeque;
import java.util.Deque;

/** Session-only UI draft. Neither real LKJ database bytes nor world NBT belong here. */
final class CompilerDraft {
    record Tunnel(String start, String end, String distance) {}

    private Tunnel tunnel = new Tunnel("26.881", "26.176", "418");
    private final Deque<Tunnel> undo = new ArrayDeque<>();

    Tunnel tunnel() {
        return tunnel;
    }

    boolean dirty() {
        return !undo.isEmpty();
    }

    boolean updateTunnel(String start, String end, String distance) {
        if (!kilometre(start) || !kilometre(end) || !distance.matches("[0-9]{1,6}")) return false;
        var next = new Tunnel(start, end, distance);
        if (!next.equals(tunnel)) {
            undo.push(tunnel);
            tunnel = next;
        }
        return true;
    }

    void undo() {
        if (!undo.isEmpty()) tunnel = undo.pop();
    }

    private static boolean kilometre(String value) {
        if (!value.matches("-?[0-9]{1,4}(\\.[0-9]{1,3})?")) return false;
        return new BigDecimal(value).abs().compareTo(new BigDecimal("9999.999")) <= 0;
    }
}
