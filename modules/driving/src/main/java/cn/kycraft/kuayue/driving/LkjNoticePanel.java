package cn.kycraft.kuayue.driving;

import cn.kycraft.kuayue.driving.card.IckglNotice;

import net.minecraft.network.FriendlyByteBuf;

import java.util.*;
import java.util.function.Consumer;

/** Physical display selection. The operator selects one issued row, never an order number alone. */
public final class LkjNoticePanel {
    public static final int PAGE_SIZE = 20;

    public enum Mode {
        NONE,
        CHOOSE,
        ORDER,
        FILTER,
        SENDING,
        COUNT,
        CHECK
    }

    public record Line(
            int number,
            String name,
            IckglNotice notice,
            String cancelled,
            boolean passed,
            int distance) {
        private void write(FriendlyByteBuf b) {
            b.writeVarInt(number);
            b.writeUtf(name, 128);
            b.writeUtf(notice.encode(), 512);
            b.writeUtf(cancelled, 8);
            b.writeBoolean(passed);
            b.writeVarInt(distance);
        }

        static Line read(FriendlyByteBuf b) {
            return new Line(
                    b.readVarInt(),
                    b.readUtf(128),
                    IckglNotice.decode(b.readUtf(512)),
                    b.readUtf(8),
                    b.readBoolean(),
                    b.readVarInt());
        }
    }

    public record Screen(
            List<Line> rows,
            List<Line> tips,
            int count,
            int selected,
            int button,
            Mode mode,
            int order,
            int serial,
            String input,
            int field,
            boolean details,
            boolean unlocked,
            long seconds,
            int progress) {
        static final Screen EMPTY =
                new Screen(
                        List.of(), List.of(), 0, -1, 0, Mode.NONE, 0, 0, "", 0, false, false, 0, 0);

        void write(FriendlyByteBuf b) {
            b.writeCollection(rows, (buf, line) -> line.write(buf));
            b.writeCollection(tips, (buf, line) -> line.write(buf));
            b.writeVarInt(count);
            b.writeVarInt(selected);
            b.writeVarInt(button);
            b.writeEnum(mode);
            b.writeVarInt(order);
            b.writeVarInt(serial);
            b.writeUtf(input, 8);
            b.writeVarInt(field);
            b.writeBoolean(details);
            b.writeBoolean(unlocked);
            b.writeVarLong(seconds);
            b.writeByte(progress);
        }

        static Screen read(FriendlyByteBuf b) {
            return new Screen(
                    b.readList(Line::read),
                    b.readList(Line::read),
                    b.readVarInt(),
                    b.readVarInt(),
                    b.readVarInt(),
                    b.readEnum(Mode.class),
                    b.readVarInt(),
                    b.readVarInt(),
                    b.readUtf(8),
                    b.readVarInt(),
                    b.readBoolean(),
                    b.readBoolean(),
                    b.readVarLong(),
                    b.readUnsignedByte());
        }
    }

    private LkjNotices.View view = LkjNotices.View.EMPTY;
    private List<LkjNotices.Row> candidates = List.of();
    private LkjNotices.Row target;
    private int cursor = -1, button, offset, field, serial, filter;
    private boolean details, shortcut, unlocked;
    private long seconds;
    private double position;
    private Mode mode = Mode.NONE;
    private String input = "";
    private int received = -1, progress;
    private long started;
    private final LkjPanels owner;

    LkjNoticePanel(LkjPanels owner) {
        this.owner = owner;
    }

    void update(LkjNotices.View next, boolean unlocked, double position, long seconds) {
        if (!Objects.equals(next.issue(), view.issue())) {
            if (mode != Mode.COUNT && mode != Mode.CHECK) reset();
        }
        this.view = next;
        this.unlocked = unlocked;
        this.position = position;
        this.seconds = seconds;
    }

    public void reset() {
        button = offset = filter = 0;
        cursor = -1;
        details = false;
        candidates = List.of();
        target = null;
        if (mode != Mode.SENDING) mode = Mode.NONE;
    }

    private boolean query() {
        return owner.page() == LkjPanels.Page.NOTICES
                || owner.page() == LkjPanels.Page.CURRENT_NOTICE;
    }

    private List<LkjNotices.Row> rows() {
        var rows = owner.page() == LkjPanels.Page.CURRENT_NOTICE ? view.current() : view.all();
        if (filter == 0) return rows;
        return rows.stream()
                .filter(r -> r.entry().notice().kind().ordinal() == filter - 1)
                .toList();
    }

    private Line line(LkjNotices.Row row) {
        String name = row.entry().name();
        if (name.isBlank()) name = Integer.toString(row.entry().notice().line());
        return new Line(
                row.index(),
                name.substring(0, Math.min(128, name.length())),
                row.entry().notice(),
                row.cancelledBy(),
                row.passed(),
                (int) Math.round(Math.max(0, row.from() - position)));
    }

    Screen screen() {
        var list = query() ? rows() : List.<LkjNotices.Row>of();
        int first = Math.min(offset, list.size());
        var page =
                list.subList(first, Math.min(first + PAGE_SIZE, list.size())).stream()
                        .map(this::line)
                        .toList();
        var tips =
                query()
                        ? List.<Line>of()
                        : (mode == Mode.CHOOSE || mode == Mode.ORDER && shortcut
                                        ? candidates
                                        : view.current())
                                .stream().limit(8).map(this::line).toList();
        return new Screen(
                page,
                tips,
                mode == Mode.COUNT ? received : list.size(),
                cursor < 0 ? -1 : cursor - offset,
                button,
                mode,
                target == null ? 0 : target.entry().notice().command(),
                serial,
                input,
                field,
                details,
                unlocked,
                seconds,
                progress);
    }

    void sending(long tick) {
        started = tick;
        progress = 0;
        received = -1;
        mode = Mode.SENDING;
    }

    void received(int count) {
        received = count;
    }

    // The host may acknowledge in one tick. Keep the transfer visible for the same
    // interval on both observers, and never advance to the receipt before the ACK.
    void tick(long tick) {
        if (mode != Mode.SENDING) return;
        progress = Math.clamp(tick - started, 0, 12);
        if (received >= 0 && progress == 12) {
            owner.open(LkjPanels.Page.NONE);
            progress = 0;
            mode = Mode.COUNT;
        }
    }

    void failed() {
        mode = Mode.NONE;
        target = null;
        progress = 0;
    }

    void released() {
        mode = Mode.NONE;
        cursor = -1;
        button = 0;
        candidates = List.of();
        target = null;
    }

    private void select(LkjNotices.Row row, int number, boolean shortcut) {
        target = row;
        serial = number;
        this.shortcut = shortcut;
        input = "";
        field = 0;
        mode = Mode.ORDER;
    }

    String context() {
        return mode + "/" + cursor + "/" + field + "/" + button + "/" + offset + "/" + view.issue();
    }

    boolean key(String key, int value, boolean moving, Consumer<LkjNotices.Release> submit) {
        if (mode == Mode.SENDING) return true;
        if (mode == Mode.COUNT || mode == Mode.CHECK) {
            if (key.equals("confirm") || key.equals("cancel") || key.equals("0")) {
                if (mode == Mode.COUNT) mode = received > 0 ? Mode.CHECK : Mode.NONE;
                else {
                    mode = Mode.NONE;
                    owner.open(LkjPanels.Page.NOTICES);
                }
            }
            return true;
        }
        if (mode == Mode.FILTER) {
            if (key.equals("up")) field = Math.floorMod(field - 1, 4);
            if (key.equals("down")) field = (field + 1) % 4;
            if (key.equals("cancel")) mode = Mode.NONE;
            if (key.equals("confirm") || key.matches("[0-3]")) {
                filter = key.equals("confirm") ? field : Integer.parseInt(key);
                cursor = -1;
                offset = 0;
                mode = Mode.NONE;
            }
            return true;
        }
        if (mode == Mode.CHOOSE) {
            if (key.equals("cancel") || key.equals("0")) mode = Mode.NONE;
            else if (key.matches("[1-8]")) {
                int n = Integer.parseInt(key);
                if (n <= candidates.size()) select(candidates.get(n - 1), n, true);
            }
            return true;
        }
        if (mode == Mode.ORDER) {
            if (key.equals("panel_focus") && value == 3) {
                field = 2;
                key = "confirm";
            }
            if (key.equals("panel_focus") && value >= 0 && value <= 2) field = value;
            if (key.equals("cancel") || key.equals("confirm") && field == 1) mode = Mode.NONE;
            else if (key.equals("confirm") && field == 2) {
                if (input.isEmpty()) field = 0;
                else {
                    submit.accept(
                            new LkjNotices.Release(
                                    view.issue(), List.of(target.index()), input, shortcut));
                }
            } else if (key.equals("confirm") || key.equals("down") || key.equals("right"))
                field = 2;
            else if (key.equals("up")) field = 0;
            else if (key.equals("left") && field != 0) field--;
            else if (key.equals("left") && !input.isEmpty())
                input = input.substring(0, input.length() - 1);
            else if (key.matches("[0-9]") && field == 0 && input.length() < 8) input += key;
            return true;
        }
        if (key.equals("store") && moving && !owner.active() && !view.current().isEmpty()) {
            candidates = view.current().stream().limit(8).toList();
            mode = Mode.CHOOSE;
            return true;
        }
        if (!query()) return false;
        var list = rows();
        if (key.equals("panel_focus")
                && value >= 0
                && value < PAGE_SIZE
                && offset + value < list.size()) {
            cursor = offset + value;
            button = 1;
            return true;
        }
        if (key.equals("left") || key.equals("right")) {
            button = Math.clamp(button + (key.equals("left") ? 1 : -1), 0, 6);
            return true;
        }
        if (key.equals("up") || key.equals("down")) {
            if (!list.isEmpty()) {
                cursor =
                        Math.clamp(
                                cursor < 0 ? offset : cursor + (key.equals("up") ? -1 : 1),
                                0,
                                list.size() - 1);
                offset = cursor / PAGE_SIZE * PAGE_SIZE;
            }
            return true;
        }
        if (key.equals("cancel")) key = "0";
        if (key.equals("confirm") && button == 1 && cursor >= 0) {
            button = 3;
            return true;
        }
        if (key.equals("confirm")) key = "" + button;
        switch (key) {
            case "0" -> owner.open(LkjPanels.Page.NONE);
            case "1" -> {
                if (!list.isEmpty()) {
                    cursor = cursor < 0 ? offset : cursor;
                    button = 1;
                }
            }
            case "2" -> details = !details;
            case "3" -> {
                if (moving || owner.page() != LkjPanels.Page.NOTICES) owner.notice("停车后在全部揭示中解锁");
                else if (cursor < 0 || cursor >= list.size()) owner.notice("请选择揭示");
                else if (!list.get(cursor).cancelledBy().isEmpty() || list.get(cursor).passed())
                    owner.notice("所选揭示已失效");
                else select(list.get(cursor), list.get(cursor).index(), false);
            }
            case "4" -> {
                mode = Mode.FILTER;
                field = filter;
            }
            case "5", "6" -> {
                offset =
                        Math.clamp(
                                offset + (key.equals("6") ? PAGE_SIZE : -PAGE_SIZE),
                                0,
                                Math.max(0, (list.size() - 1) / PAGE_SIZE * PAGE_SIZE));
                cursor = -1;
                button = 0;
            }
        }
        return true;
    }
}
