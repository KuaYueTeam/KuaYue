package cn.kycraft.kuayue.content.scheduling.dmis.client;

import static cn.kycraft.kuayue.client.ui.DeskPaint.*;

import cn.kycraft.kuayue.client.ui.DeskPaint;

/** Original pixel drawings for the two STPC tool strips. Coordinates are in desktop pixels. */
final class StationTools {
    private StationTools() {}

    static final int[] REGISTER = {
        10, 47, 78, 109, 146, 177, 208, 246, 277, 312, 343, 381, 412, 450, 481, 516, 553
    };

    static void draw(DeskPaint p, int i, int x, boolean register, boolean selected) {
        if (selected || p.hover(x, 44, 30, 29)) p.bevel(x, 44, 30, 29, selected);
        if (register
                && (i == 1 || i == 4 || i == 7 || i == 9 || i == 11 || i == 13 || i == 15
                        || i == 16)) {
            p.edge(x - 4, 45, 2, 26, GRAY, WHITE);
        }
        int a = x + 14, b = 58;
        int sky = 0xff78e8ff;
        int symbol = register ? i : new int[] {17, 18, 2, 19, 20, 15}[i];
        switch (symbol) {
            case 0 -> {
                p.fill(a - 6, b - 10, 12, 10, WHITE);
                p.box(a - 6, b - 10, 12, 10, GRAY);
                p.fill(a - 10, b - 3, 20, 10, GRAY);
                p.edge(a - 10, b - 3, 20, 10, WHITE, DARK);
                p.fill(a - 6, b + 2, 12, 8, WHITE);
                p.box(a - 6, b + 2, 12, 8, DARK);
                p.fill(a + 6, b - 1, 2, 2, GREEN);
            }
            case 1 -> {
                p.line(a - 2, b - 3, a + 6, b + 7, DARK, 4);
                p.line(a - 3, b - 4, a + 5, b + 6, 0xffffab25, 2);
                p.circle(a - 4, b - 5, 5, DARK);
                p.circle(a - 4, b - 5, 4, YELLOW);
                p.circle(a - 4, b - 5, 2, FACE);
                p.line(a + 4, b + 4, a + 7, b + 2, DARK, 2);
            }
            case 2 -> {
                p.circle(a, b, 11, WHITE);
                p.circle(a, b, 10, NAVY);
                p.circle(a - 1, b - 1, 8, 0xff188dca);
                p.circle(a - 2, b - 4, 4, 0xff7cec58);
                p.circle(a + 4, b + 1, 3, GREEN);
                p.line(a - 10, b + 8, a + 9, b - 8, YELLOW, 2);
            }
            case 3, 11, 13 -> {
                if (symbol != 13) {
                    p.fill(a - 10, b - 8, 17, 16, WHITE);
                    p.box(a - 10, b - 8, 17, 16, NAVY);
                    p.fill(a - 8, b - 5, 12, 1, BLUE);
                    p.fill(a - 8, b - 2, 12, 1, BLUE);
                }
                p.line(a, b, a + 8, b + 9, NAVY, 3);
                p.circle(a - 1, b - 3, 7, NAVY);
                p.circle(a - 1, b - 3, 6, sky);
                p.circle(a - 3, b - 5, 2, WHITE);
            }
            case 4, 5, 6 -> {
                for (int j = -10; j <= 10; j++) {
                    int r = 10 - Math.abs(j);
                    p.fill(a - r, b + j, r * 2 + 1, 1, BLACK);
                    if (r > 1) p.fill(a - r + 1, b + j, r * 2 - 1, 1, YELLOW);
                }
                p.fill(a - 1, b - 5, 3, 11, BLACK);
                for (int j = 0; j < 4; j++) {
                    if (i != 5) p.fill(a - j, b + 5 - j, 1 + j * 2, 1, BLACK);
                    if (i != 4) p.fill(a - j, b - 5 + j, 1 + j * 2, 1, BLACK);
                }
            }
            case 7, 8 -> p.center(i == 7 ? "客货" : "主支", x, 45, 30, 26, BLACK);
            case 9, 10 -> {
                p.circle(a - 3, b - 2, 8, GRAY);
                p.circle(a - 3, b - 2, 6, WHITE);
                p.circle(a - 3, b - 2, 5, DARK);
                p.fill(a - 6, b + 5, 5, 4, GRAY);
                p.line(a + 6, b - 5, a + 8, b - 1, i == 9 ? GRAY : BLUE);
                p.line(a + 8, b - 1, a + 6, b + 4, i == 9 ? GRAY : BLUE);
            }
            case 12, 14 -> {
                if (i == 12) {
                    p.fill(a - 9, b - 9, 16, 18, WHITE);
                    p.box(a - 9, b - 9, 16, 18, GRAY);
                }
                p.line(a - 8, b - 8, a + 7, b + 7, NAVY, 4);
                p.line(a - 8, b - 8, a + 6, b + 6, YELLOW, 2);
            }
            case 15 -> {
                p.line(a + 7, b - 6, a + 10, b, DARK, 2);
                p.line(a + 10, b, a + 6, b + 6, DARK, 2);
                p.line(a + 6, b + 6, a - 6, b - 4, GRAY, 3);
                p.arrow(a - 7, b - 4, 2, DARK);
            }
            case 16 -> {
                p.circle(a, b, 11, WHITE);
                p.circle(a, b, 9, BLUE);
                p.center("?", x, 46, 29, 25, WHITE);
            }
            case 17 -> {
                for (int delta : new int[] {-6, 6, 0}) {
                    int head = delta == 0 ? b - 1 : b - 6;
                    p.circle(a + delta, head + 5, 5, delta == 0 ? NAVY : TEAL);
                    p.circle(a + delta, head, 4, 0xffffd596);
                }
            }
            case 18 -> {
                p.fill(a - 8, b - 10, 16, 20, WHITE);
                p.box(a - 8, b - 10, 16, 20, GRAY);
                p.center("T", x, 46, 29, 25, NAVY);
            }
            case 19, 20 -> p.center(symbol == 19 ? "令" : "码", x, 46, 29, 25, RED);
        }
    }
}
