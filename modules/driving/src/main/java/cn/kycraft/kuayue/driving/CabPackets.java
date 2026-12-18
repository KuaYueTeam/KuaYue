package cn.kycraft.kuayue.driving;

import com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerMenu;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.*;

public final class CabPackets {
    /** UI fields independent of curve initialization and runtime transport. */
    public record Dashboard(
            boolean connected,
            int speed,
            int power,
            int direction,
            int brakeI,
            int brakeD,
            LkjSession.Page page,
            int focus,
            boolean selecting,
            boolean invalid,
            List<String> settings,
            List<String> draft,
            LkjPanels.View panels,
            CirSession.View cir,
            CircuitPanelState circuit) {
        public Dashboard {
            settings = List.copyOf(settings);
            draft = List.copyOf(draft);
        }

        public Dashboard(
                boolean connected,
                int speed,
                int power,
                int direction,
                int brakeI,
                int brakeD,
                LkjSession.Page page,
                int focus,
                boolean selecting,
                boolean invalid,
                List<String> settings,
                List<String> draft,
                LkjPanels.View panels,
                CirSession.View cir) {
            this(
                    connected,
                    speed,
                    power,
                    direction,
                    brakeI,
                    brakeD,
                    page,
                    focus,
                    selecting,
                    invalid,
                    settings,
                    draft,
                    panels,
                    cir,
                    CircuitPanelState.disconnected());
        }
    }

    /** Complete logical state for server equality checks and resolved client presentation. */
    public record View(
            Dashboard dashboard,
            LkjCurveInput curve,
            LkjRouteView route,
            LkjMaintenance.View maintenance) {
        public View(Dashboard dashboard, LkjCurveInput curve) {
            this(dashboard, curve, LkjRouteView.empty(), LkjMaintenance.View.empty());
        }

        public View withDisplay(LkjRouteView route, LkjMaintenance.View maintenance) {
            return new View(dashboard, curve, route, maintenance);
        }

        public View {
            Objects.requireNonNull(dashboard);
            Objects.requireNonNull(curve);
        }

        public View(
                boolean connected,
                int speed,
                int power,
                int direction,
                int brakeI,
                int brakeD,
                LkjSession.Page page,
                int focus,
                boolean selecting,
                boolean invalid,
                List<String> settings,
                List<String> draft,
                LkjPanels.View panels,
                CirSession.View cir,
                LkjCurveInput curve) {
            this(
                    new Dashboard(
                            connected, speed, power, direction, brakeI, brakeD, page, focus,
                            selecting, invalid, settings, draft, panels, cir),
                    curve);
        }

        public boolean connected() {
            return dashboard.connected();
        }

        public int speed() {
            return dashboard.speed();
        }

        public int power() {
            return dashboard.power();
        }

        public int direction() {
            return dashboard.direction();
        }

        public int brakeI() {
            return dashboard.brakeI();
        }

        public int brakeD() {
            return dashboard.brakeD();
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

        public CirSession.View cir() {
            return dashboard.cir();
        }

        public CircuitPanelState circuit() {
            return dashboard.circuit();
        }

        public View withHandles(CabState state) {
            return new View(
                    new Dashboard(
                            connected(),
                            speed(),
                            state.power,
                            state.direction,
                            state.brakeI,
                            state.brakeD,
                            page(),
                            focus(),
                            selecting(),
                            invalid(),
                            settings(),
                            draft(),
                            panels(),
                            cir(),
                            circuit()),
                    curve);
        }

        public View withCircuit(CircuitPanelState circuit) {
            return new View(
                    new Dashboard(
                            connected(),
                            speed(),
                            power(),
                            direction(),
                            brakeI(),
                            brakeD(),
                            page(),
                            focus(),
                            selecting(),
                            invalid(),
                            settings(),
                            draft(),
                            panels(),
                            cir(),
                            circuit),
                    curve);
        }

        public View(
                boolean connected,
                int speed,
                int power,
                int direction,
                int brakeI,
                int brakeD,
                LkjSession.Page page,
                int focus,
                boolean selecting,
                boolean invalid,
                List<String> settings,
                List<String> draft) {
            this(
                    connected,
                    speed,
                    power,
                    direction,
                    brakeI,
                    brakeD,
                    page,
                    focus,
                    selecting,
                    invalid,
                    settings,
                    draft,
                    LkjPanels.View.empty(),
                    CirSession.View.empty(),
                    LkjCurveInput.unavailable(
                            connected
                                    ? LkjCurve.Status.VEHICLE_UNCONFIGURED
                                    : LkjCurve.Status.DISCONNECTED));
        }

        public static View empty() {
            return of(new CabState(), new LkjSession(), new CirSession(), false, 0);
        }

        static View of(
                CabState state, LkjSession session, CirSession cir, boolean connected, int speed) {
            return new View(
                    connected,
                    speed,
                    state.power,
                    state.direction,
                    state.brakeI,
                    state.brakeD,
                    session.page,
                    session.focus,
                    session.selecting,
                    session.invalid,
                    state.settings.values(),
                    session.draft.values(),
                    session.panels.view(),
                    cir.view(),
                    state.lkjCurve.snapshot(connected));
        }

        public LkjSettings parameters(boolean editing) {
            var result = new LkjSettings();
            var values = editing ? draft() : settings();
            for (var f : LkjSettings.Field.values()) result.set(f, values.get(f.ordinal()));
            return result;
        }
    }

    public record Action(int menu, String action, int value, long epoch, long request)
            implements CustomPacketPayload {
        public Action(int menu, String action, int value) {
            this(menu, action, value, 0, 0);
        }

        public static final Type<Action> TYPE =
                new Type<>(ResourceLocation.parse("kuayue:cab_action"));

        @Override
        public Type<Action> type() {
            return TYPE;
        }
    }

    public record Snapshot(
            int menu,
            Dashboard dashboard,
            LkjCurveSync.Update curve,
            long epoch,
            LkjRouteView route,
            LkjMaintenance.View maintenance)
            implements CustomPacketPayload {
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
                    view.maintenance());
        }

        public View resolve(LkjCurveSync.Receiver receiver) {
            var input =
                    receiver.accept(
                            dashboard.connected()
                                    ? curve
                                    : new LkjCurveSync.Update(
                                            LkjCurve.Status.DISCONNECTED, null, null));
            return new View(dashboard, input, route, maintenance);
        }

        public static final Type<Snapshot> TYPE =
                new Type<>(ResourceLocation.parse("kuayue:cab_view"));

        @Override
        public Type<Snapshot> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        // Circuit panel state travels with the dashboard, independently of curve configuration.
        var registrar = event.registrar("12");
        registrar.playToServer(
                Action.TYPE,
                StreamCodec.of(
                        (b, p) -> {
                            b.writeVarInt(p.menu);
                            b.writeUtf(p.action, 64);
                            b.writeVarInt(p.value);
                            b.writeVarLong(p.epoch);
                            b.writeVarLong(p.request);
                        },
                        b ->
                                new Action(
                                        b.readVarInt(),
                                        b.readUtf(64),
                                        b.readVarInt(),
                                        b.readVarLong(),
                                        b.readVarLong())),
                (p, c) -> {
                    if (c.player() instanceof ServerPlayer player
                            && player.containerMenu instanceof ModularUIContainerMenu m
                            && m.containerId == p.menu
                            && m.uiHolder instanceof CabMenu cab
                            && cab.isStillValid(player))
                        cab.action(p.action, p.value, p.epoch, p.request);
                });
        registrar.playToClient(
                Snapshot.TYPE,
                StreamCodec.of(CabPackets::write, CabPackets::read),
                (p, c) -> {
                    if (c.player().containerMenu instanceof ModularUIContainerMenu m
                            && m.containerId == p.menu
                            && m.uiHolder instanceof CabMenu cab) {
                        cab.view = p.resolve(cab.curveReceiver);
                        cab.viewEpoch = p.epoch;
                    }
                });
    }

    static void write(RegistryFriendlyByteBuf b, Snapshot packet) {
        b.writeVarInt(packet.menu);
        b.writeVarLong(packet.epoch);
        var v = packet.dashboard;
        b.writeBoolean(v.connected);
        b.writeVarInt(v.speed);
        b.writeVarInt(v.power);
        b.writeVarInt(v.direction);
        b.writeVarInt(v.brakeI);
        b.writeVarInt(v.brakeD);
        b.writeEnum(v.page);
        b.writeVarInt(v.focus);
        b.writeBoolean(v.selecting);
        b.writeBoolean(v.invalid);
        v.settings.forEach(s -> b.writeUtf(s, 8));
        v.draft.forEach(s -> b.writeUtf(s, 8));
        b.writeEnum(v.panels.page());
        b.writeVarInt(v.panels.focus());
        writeValues(b, v.panels.values());
        b.writeUtf(v.panels.message(), 128);
        b.writeVarInt(v.panels.flags());
        b.writeEnum(v.cir.page());
        b.writeVarInt(v.cir.focus());
        writeValues(b, v.cir.values());
        b.writeUtf(v.cir.message(), 128);
        b.writeVarInt(v.cir.flags());
        v.circuit.write(b);
        LkjCurveSync.write(b, packet.curve);
        packet.route.write(b);
        packet.maintenance.write(b);
    }

    private static void writeValues(RegistryFriendlyByteBuf b, List<String> values) {
        if (values.size() > 16) throw new IllegalArgumentException("device fields");
        b.writeVarInt(values.size());
        values.forEach(s -> b.writeUtf(s, 32));
    }

    private static List<String> readValues(RegistryFriendlyByteBuf b) {
        int count = b.readVarInt();
        if (count < 0 || count > 16) throw new IllegalArgumentException("device fields");
        var values = new ArrayList<String>();
        for (int i = 0; i < count; i++) values.add(b.readUtf(32));
        return List.copyOf(values);
    }

    static Snapshot read(RegistryFriendlyByteBuf b) {
        int menu = b.readVarInt();
        long epoch = b.readVarLong();
        boolean connected = b.readBoolean();
        int speed = b.readVarInt(),
                power = b.readVarInt(),
                direction = b.readVarInt(),
                bi = b.readVarInt(),
                bd = b.readVarInt();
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
                        b.readVarInt());
        var cir =
                new CirSession.View(
                        b.readEnum(CirSession.Page.class),
                        b.readVarInt(),
                        readValues(b),
                        b.readUtf(128),
                        b.readVarInt());
        var circuit = CircuitPanelState.read(b);
        var curve = LkjCurveSync.read(b);
        return new Snapshot(
                menu,
                new Dashboard(
                        connected, speed, power, direction, bi, bd, page, focus, selecting, invalid,
                        settings, draft, panels, cir, circuit),
                curve,
                epoch,
                LkjRouteView.read(b),
                LkjMaintenance.View.read(b));
    }
}
