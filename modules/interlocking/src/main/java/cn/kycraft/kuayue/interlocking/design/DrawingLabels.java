package cn.kycraft.kuayue.interlocking.design;

import java.util.BitSet;

/** One screen-space mask for rails, symbols, annotations and the hit boxes drawn over them. */
final class DrawingLabels {
    record Slot(int left, int top) {}

    private final BitSet used = new BitSet();
    private int width, height;

    void start(int width, int height) {
        this.width = width;
        this.height = height;
        used.clear();
    }

    void reserve(int left, int top, int right, int bottom) {
        int from = Math.max(0, left), to = Math.min(width, right);
        if (from >= to) return;
        for (int y = Math.max(0, top); y < Math.min(height, bottom); y++)
            used.set(y * width + from, y * width + to);
    }

    void rail(int x, int y, int endX, int endY) {
        if (Math.max(x, endX) < 0 || Math.min(x, endX) >= width
                || Math.max(y, endY) < 0 || Math.min(y, endY) >= height) return;
        int dy = endY - y, dx = endX - x;
        if (dy == 0 || dx == 0) {
            reserve(Math.min(x, endX) - 1, Math.min(y, endY) - 1,
                    Math.max(x, endX) + 2, Math.max(y, endY) + 2);
            return;
        }
        int steps = Math.max(Math.abs(dx), Math.abs(dy));
        for (int i = 0; i <= steps; ++i) {
            int px = x + Math.round((float) dx * i / steps);
            int py = y + Math.round((float) dy * i / steps);
            reserve(px - 1, py - 1, px + 2, py + 2);
        }
    }

    private boolean free(int x, int y, int w, int h) {
        if (x < 2 || y < 2 || x + w > width - 2 || y + h > height - 2) return false;
        for (int row = y; row < y + h; row++) {
            int cell = row * width + x;
            int next = used.nextSetBit(cell);
            if (next >= 0 && next < cell + w) return false;
        }
        return true;
    }

    // Prefer the closest clear row. Never fall back to painting on top of a rail or a control.
    Slot place(int x, int y, int w, int h, int rows, int side) {
        if (w + 4 > width || x < 0 || x > width || y < 0 || y > height) return null;
        int start = Math.clamp(x - w / 2, 2, width - w - 2);
        for (int i = 0; i < rows; i++) {
            int up = y - 6 - h - i * (h + 2), down = y + 6 + i * (h + 2);
            for (int j = 0; j <= side * 2; j++) {
                int left = start + (j % 2 == 0 ? -1 : 1) * ((j + 1) / 2) * 6;
                int top = free(left, up, w, h) ? up : free(left, down, w, h) ? down : -1;
                if (top < 0) continue;
                reserve(left - 2, top - 1, left + w + 2, top + h + 1);
                return new Slot(left, top);
            }
        }
        return null;
    }
}
