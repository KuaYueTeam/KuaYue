package cn.kycraft.kuayue.driving;

import net.minecraft.network.RegistryFriendlyByteBuf;

import java.util.*;

public final class LkjDisplayData {
    /** LKJ presentation fields owned by the removable display. */
    public record Dashboard(
            boolean connected,
            int speed,
            LkjSession.Page page,
            int focus,
            boolean selecting,
            boolean invalid,
            List<String> settings,
            List<String> draft,
            LkjPanels.View panels) {
        public Dashboard {
            settings = List.copyOf(settings);
            draft = List.copyOf(draft);
            if (settings.size() != LkjSettings.Field.values().length
                    || draft.size() != LkjSettings.Field.values().length)
                throw new IllegalArgumentException("LKJ parameter count");
        }
    }

    /** Complete logical state for server equality checks and resolved client presentation. */
    public record View(
            Dashboard dashboard,
            LkjCurveInput curve,
            LkjRouteView route,
            LkjMaintenance.View maintenance,
            LkjSpeedHistory.View history) {
        public View(Dashboard dashboard, LkjCurveInput curve, LkjRouteView route,
                LkjMaintenance.View maintenance) {
            this(dashboard, curve, route, maintenance, LkjSpeedHistory.EMPTY);
        }

        public View(Dashboard dashboard, LkjCurveInput curve) {
            this(dashboard, curve, LkjRouteView.empty(), LkjMaintenance.View.empty());
        }

        public View withDisplay(LkjRouteView route, LkjMaintenance.View maintenance) {
            return new View(dashboard, curve, route, maintenance, history);
        }

        public View {
            Objects.requireNonNull(dashboard);
            Objects.requireNonNull(curve);
            Objects.requireNonNull(history);
        }

        public boolean connected() {
            return dashboard.connected();
        }

        public int speed() {
            return dashboard.speed();
        }

        public LkjSession.Page page() {
            return dashboard.page();
        }

        public int focus() {
            return dashboard.focus();
        }

        public boolean selecting() {
            return dashboard.selecting();
        }

        public boolean invalid() {
            return dashboard.invalid();
        }

        public List<String> settings() {
            return dashboard.settings();
        }

        public List<String> draft() {
            return dashboard.draft();
        }

        public LkjPanels.View panels() {
            return dashboard.panels();
        }

        public static View empty() {
            return of(new LkjState(), new LkjSession(), false, 0);
        }

        static View of(LkjState state, LkjSession session, boolean connected, int speed) {
            return new View(
                    new Dashboard(
                            connected,
                            speed,
                            session.page,
                            session.focus,
                            session.selecting,
                            session.invalid,
                            state.settings.values(),
                            session.draft.values(),
                            session.panels.view()),
                    state.lkjCurve.snapshot(connected));
        }

        public LkjSettings parameters(boolean editing) {
            var result = new LkjSettings();
            var values = editing ? draft() : settings();
            for (var f : LkjSettings.Field.values()) result.set(f, values.get(f.ordinal()));
            return result;
        }
    }

    public record Snapshot(
            int menu,
            Dashboard dashboard,
            LkjCurveSync.Update curve,
            long epoch,
            LkjRouteView route,
            LkjMaintenance.View maintenance,
            LkjHistorySync.Update history) {
        public Snapshot(int menu, Dashboard dashboard, LkjCurveSync.Update curve, long epoch,
                LkjRouteView route, LkjMaintenance.View maintenance) {
            this(menu, dashboard, curve, epoch, route, maintenance,
                    new LkjHistorySync.Update(0, false, false, 0, List.of()));
        }

        public Snapshot(int menu, View view, LkjCurveSync.Sender sender) {
            this(menu, view, sender, 0);
        }

        public Snapshot(int menu, Dashboard dashboard, LkjCurveSync.Update curve) {
            this(menu, dashboard, curve, 0, LkjRouteView.empty(), LkjMaintenance.View.empty());
        }

        public Snapshot(int menu, View view, LkjCurveSync.Sender sender, long epoch) {
            this(
                    menu,
                    view.dashboard(),
                    sender.update(view.curve()),
                    epoch,
                    view.route(),
                    view.maintenance(),
                    sender.history.update(view.history()));
        }

        public View resolve(LkjCurveSync.Receiver receiver) {
            var input =
                    receiver.accept(
                            dashboard.connected()
                                    ? curve
                                    : new LkjCurveSync.Update(
                                            LkjCurve.Status.DISCONNECTED, null, null));
            return new View(dashboard, input, route, maintenance, receiver.history.accept(history));
        }
    }

    public static void write(RegistryFriendlyByteBuf b, Snapshot packet) {
        b.writeVarInt(packet.menu);
        b.writeVarLong(packet.epoch);
        var v = packet.dashboard;
        b.writeBoolean(v.connected);
        b.writeVarInt(v.speed);
        b.writeEnum(v.page);
        b.writeVarInt(v.focus);
        b.writeBoolean(v.selecting);
        b.writeBoolean(v.invalid);
        v.settings.forEach(s -> b.writeUtf(s, 8));
        v.draft.forEach(s -> b.writeUtf(s, 8));
        b.writeEnum(v.panels.page());
        b.writeVarInt(v.panels.focus());
        writeValues(b, v.panels.values());
        b.writeUtf(LkjRouteView.clip(v.panels.message(), 128), 128);
        b.writeVarInt(v.panels.flags());
        v.panels.notices().write(b);
        var confirmation = v.panels.confirmation();
        b.writeUtf(confirmation.station());
        b.writeVarInt(confirmation.changed());
        LkjCurveSync.write(b, packet.curve);
        packet.route.write(b);
        packet.maintenance.write(b);
        packet.history.write(b);
    }

    // Maintenance values plus the read-only performance source.
    private static final int MAX_PANEL_VALUES = LkjPerformance.SIZE + 1;

    private static void writeValues(RegistryFriendlyByteBuf b, List<String> values) {
        if (values.size() > MAX_PANEL_VALUES) throw new IllegalArgumentException("device fields");
        b.writeVarInt(values.size());
        values.forEach(s -> b.writeUtf(s, 32));
    }

    private static List<String> readValues(RegistryFriendlyByteBuf b) {
        int count = b.readVarInt();
        if (count < 0 || count > MAX_PANEL_VALUES) throw new IllegalArgumentException("device fields");
        var values = new ArrayList<String>();
        for (int i = 0; i < count; i++) values.add(b.readUtf(32));
        return List.copyOf(values);
    }

    public static Snapshot read(RegistryFriendlyByteBuf b) {
        int menu = b.readVarInt();
        long epoch = b.readVarLong();
        boolean connected = b.readBoolean();
        int speed = b.readVarInt();
        var page = b.readEnum(LkjSession.Page.class);
        int focus = b.readVarInt();
        boolean selecting = b.readBoolean(), invalid = b.readBoolean();
        var settings = new ArrayList<String>();
        var draft = new ArrayList<String>();
        for (var f : LkjSettings.Field.values()) settings.add(b.readUtf(8));
        for (var f : LkjSettings.Field.values()) draft.add(b.readUtf(8));
        var panels =
                new LkjPanels.View(
                        b.readEnum(LkjPanels.Page.class),
                        b.readVarInt(),
                        readValues(b),
                        b.readUtf(128),
                        b.readVarInt(),
                        LkjNoticePanel.Screen.read(b),
                        new LkjSettings.Confirmation(b.readUtf(), b.readVarInt()));
        var curve = LkjCurveSync.read(b);
        return new Snapshot(
                menu,
                new Dashboard(
                        connected, speed, page, focus, selecting, invalid, settings, draft, panels),
                curve,
                epoch,
                LkjRouteView.read(b),
                LkjMaintenance.View.read(b),
                LkjHistorySync.Update.read(b));
    }
}
