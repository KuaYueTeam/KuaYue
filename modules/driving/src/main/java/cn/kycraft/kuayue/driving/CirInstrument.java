package cn.kycraft.kuayue.driving;

import cn.kycraft.kuayue.storage.RailwayNbt;

import cn.kycraft.kuayue.radio.GsmNetwork;
import cn.kycraft.kuayue.radio.RadioDispatch;


import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;

import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

/** Radio actions, configuration and synchronization belong to this item. */
public final class CirInstrument implements InstrumentRuntime {
    private final CompoundTag unreadable;
    // A menu may outlive an inventory reload. Never reuse an epoch from a prior runtime,
    // even if the same item snapshot is loaded twice during one server session.
    private static final AtomicLong EPOCHS = new AtomicLong();
    private final CirSession session;
    private final InstrumentNavigation navigation = new InstrumentNavigation();

    @Override
    public boolean acceptsEpoch(String key, long input) {
        return navigation.permits(key, input, epoch());
    }

    private final UUID id;
    private final Set<ServerPlayer> observers = new HashSet<>();
    private GsmNetwork.Port port;
    private ServerLevel level;
    private BlockPos position;
    private boolean mobile;
    private Context carriage;

    @Override public void connect(Context context) { carriage = context; }
    @Override public void refresh(Context context) { carriage = context; }

    private String equipmentFault() {
        if (unreadable != null) return "CIR 数据错误";
        return carriage != null && carriage.hasController() ? "" : "机车控制器未连接";
    }

    private long lastTick;
    private long epoch = EPOCHS.incrementAndGet();
    private boolean persistenceDirty;

    public CirInstrument(UUID id, CompoundTag data) {
        this.id = id;
        CirSession loaded;
        CompoundTag original = null;
        try {
            loaded = loadSession(data);
        } catch (RuntimeException failure) {
            original = data.copy();
            loaded = new CirSession();
            com.mojang.logging.LogUtils.getLogger().warn("CIR {} 会话不可读，保留原件并停止入网", id, failure);
        }
        session = loaded;
        unreadable = original;
    }

    private static CirSession loadSession(CompoundTag data) {
        if (data == null || data.isEmpty()) return new CirSession();
        RailwayNbt.check(data);
        if (!data.contains("RadioSession", Tag.TAG_COMPOUND))
            throw new IllegalArgumentException("CIR 会话无效");
        var radio = RailwayNbt.model(data.get("RadioSession"), CirSession.class);
        radio.view();
        return radio;
    }

    @Override
    public void worldTick(ServerLevel server, BlockPos pos) {
        update(server, pos, false);
        broadcast.stationary(server, pos, id, this);
    }

    @Override
    public void carrierTick(ServerLevel server) {
        update(server, null, true);
    }

    void carrierTick(ServerLevel server, BlockPos worldPos) {
        update(server, worldPos, true);
    }

    private void update(ServerLevel server, BlockPos pos, boolean moving) {
        if (unreadable != null) return;
        if (level != server || mobile != moving || port != null && !port.attached()) disconnect();
        level = server;
        mobile = moving;
        position = pos;
        lastTick = server.getGameTime();
        if (!session.powered()) {
            disconnect();
            return;
        }
        if (port == null) {
            var network = GsmNetwork.get(server);
            java.util.function.BooleanSupplier connected =
                    () -> server.getGameTime() - lastTick <= 40
                            && (mobile || position != null && server.hasChunkAt(position));
            port = mobile
                    ? network.attachMobile(id, server, () -> position, connected, session.channel())
                    : network.attach(id, server, () -> position, connected, session.channel());
            if (port != null) RadioDispatch.receive(port, this::receive, session::retains);
        }
        session.network(port);
    }

    private boolean receive(RadioDispatch.Document doc) {
        if (!session.matchesRegistration(doc)) return false;
        if (session.received(doc)) return true;
        if (!session.receive(doc)) return false;
        if (!observers.isEmpty()) session.present();
        persistenceDirty = true;
        epoch = EPOCHS.incrementAndGet();
        for (var player : observers) {
            player.displayClientMessage(
                    Component.literal(
                            "CIR · "
                                    + doc.train()
                                    + " "
                                    + (doc.advice() ? "进路预告" : "收到第 " + doc.number() + " 号调度命令")),
                    true);
            player.playNotifySound(
                    SoundEvents.EXPERIENCE_ORB_PICKUP,
                    SoundSource.PLAYERS,
                    0.7f,
                    doc.advice() ? 1.5f : 0.8f);
        }
        return true;
    }

    @Override
    public void observe(ServerPlayer player) {
        observers.add(player);
        if (session.present()) {
            persistenceDirty = true;
            epoch = EPOCHS.incrementAndGet();
        }
    }

    @Override
    public void releaseObserver(ServerPlayer player) {
        observers.remove(player);
    }

    private void disconnect() {
        if (port != null) port.close();
        port = null;
        session.network(null);
    }

    @Override
    public void close() {
        carriage = null;
        disconnect();
        broadcast.clear();
        observers.clear();
        level = null;
    }

    /** Server-side integration point for independent protocol handlers on this radio. */
    public Optional<GsmNetwork.Port> radio() {
        return Optional.ofNullable(port).filter(GsmNetwork.Port::attached);
    }

    public long epoch() {
        return epoch;
    }

    public String interactionContext() {
        return session.interactionContext();
    }

    public void action(ServerPlayer player, String action, int value) {
        if (!acceptsAction(action, value)) return;
        long source = epoch();
        var menu = session.navigationTarget();
        var before = interactionContext();
        if (action.equals("focus")) session.focus(value);
        else if (action.equals("choose")) session.chooseMenu(value);
        else if (action.equals("tune")) session.tune(value);
        else if (action.equals("record")) session.chooseRecord(value);
        else session.key(action, player == null ? "" : player.getGameProfile().getName());
        if (level != null) update(level, position, mobile);
        if (!observers.isEmpty()) session.present();
        persistenceDirty = true;
        if (!before.equals(interactionContext()) || action.equals("confirm"))
            epoch = EPOCHS.incrementAndGet();
        navigation.advance(action, source, epoch(), menu != null && menu.equals(session.navigationTarget()));
    }

    @Override
    public boolean acceptsAction(String action, int value) {
        return unreadable == null && (!action.equals("focus") || session.changesFocus(value));
    }

    @Override
    public boolean consumePersistenceDirty() {
        boolean dirty = persistenceDirty;
        persistenceDirty = false;
        return dirty;
    }

    private final CabScreenSync broadcast = new CabScreenSync();

    CabScreenSync broadcast() {
        return broadcast;
    }

    public CompoundTag snapshot(ServerPlayer player) {
        return screen();
    }

    CompoundTag screen() {
        var t = new CompoundTag();
        t.put("View", RailwayNbt.fields(session.view()));
        t.putString("EquipmentFault", equipmentFault());
        return t;
    }

    static CompoundTag disconnected(CompoundTag state) {
        try {
            var radio = loadSession(state);
            radio.powerOff();
            return store(radio);
        } catch (RuntimeException failure) {
            // Never activate an unreadable session or replace its permanent history on removal.
            return state.copy();
        }
    }

    public CompoundTag save() {
        return unreadable == null ? store(session) : unreadable.copy();
    }

    private static CompoundTag store(CirSession session) {
        var t = new CompoundTag();
        RailwayNbt.stamp(t);
        t.put("RadioSession", RailwayNbt.fields(session));
        return t;
    }

    public Status status() {
        if (unreadable != null) return new Status(Lamp.FAULT, "CIR · 会话资料不可读", Long.MIN_VALUE);
        var info = session.view().radio();
        var fault = equipmentFault();
        if (info.power() && !fault.isEmpty()) return new Status(Lamp.FAULT, fault, Long.MIN_VALUE);
        return new Status(
                !info.power()
                        ? Lamp.OFF
                        : !info.online()
                                ? Lamp.FAULT
                                : info.inbox().unread() > 0 ? Lamp.ACTIVE : Lamp.READY,
                "CIR · " + info.status(),
                Long.MIN_VALUE);
    }

    public static CirSession.View view(CompoundTag tag) {
        if (tag == null || !tag.contains("View", Tag.TAG_COMPOUND)) return CirSession.View.empty();
        return RailwayNbt.model(tag.get("View"), CirSession.View.class);
    }
}
