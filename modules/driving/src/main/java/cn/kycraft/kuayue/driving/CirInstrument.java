package cn.kycraft.kuayue.driving;

import cn.kycraft.kuayue.radio.GsmNetwork;
import cn.kycraft.kuayue.radio.RadioDispatch;

import com.google.gson.Gson;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

/** Radio actions, configuration and synchronization belong to this item. */
public final class CirInstrument implements InstrumentRuntime {
    private static final Gson JSON = new Gson();
    // A menu may outlive an inventory reload. Never reuse an epoch from a prior runtime,
    // even if the same item snapshot is loaded twice during one server session.
    private static final AtomicLong EPOCHS = new AtomicLong();
    private final CirSession session;
    private final UUID id;
    private final Set<ServerPlayer> observers = new HashSet<>();
    private GsmNetwork.Port port;
    private ServerLevel level;
    private BlockPos position;
    private long lastTick;
    private long epoch = EPOCHS.incrementAndGet();
    private boolean persistenceDirty;

    public CirInstrument(UUID id, CompoundTag data) {
        this.id = id;
        session = loadSession(data);
    }

    private static CirSession loadSession(CompoundTag data) {
        if (data == null) return new CirSession();
        String raw =
                data.contains("RadioSession", Tag.TAG_BYTE_ARRAY)
                        ? new String(data.getByteArray("RadioSession"), StandardCharsets.UTF_8)
                        : data.contains("Session", Tag.TAG_STRING)
                                ? data.getString("Session")
                                : null;
        if (raw == null || raw.isBlank()) return new CirSession();
        try {
            var parsed = JSON.fromJson(raw, CirSession.class);
            return parsed != null ? parsed : new CirSession();
        } catch (com.google.gson.JsonParseException ignored) {
            return new CirSession();
        }
    }

    @Override
    public void worldTick(ServerLevel server, BlockPos pos) {
        update(server, pos);
    }

    @Override
    public void carrierTick(ServerLevel server) {
        update(server, null);
    }

    private void update(ServerLevel server, BlockPos pos) {
        if (level != server) disconnect();
        level = server;
        position = pos;
        lastTick = server.getGameTime();
        if (!session.powered()) {
            disconnect();
            return;
        }
        if (port != null && !port.attached()) disconnect();
        if (port == null) {
            port =
                    GsmNetwork.get(server)
                            .attach(
                                    id,
                                    server,
                                    () -> position,
                                    () ->
                                            server.getGameTime() - lastTick <= 40
                                                    && (position == null
                                                            || server.hasChunkAt(position)),
                                    session.channel());
            if (port != null) RadioDispatch.receive(port, this::receive, session::retains);
        }
        session.network(port);
    }

    private boolean receive(RadioDispatch.Document doc) {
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
        disconnect();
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
        var v = session.view();
        return v.page() + "/" + v.focus();
    }

    public void action(ServerPlayer player, String action, int value) {
        var before = interactionContext();
        if (action.equals("focus")) session.focus(value);
        else if (action.equals("choose")) session.chooseMenu(value);
        else if (action.equals("tune")) session.tune(value);
        else if (action.equals("record")) session.chooseRecord(value);
        else session.key(action, player == null ? "" : player.getGameProfile().getName());
        if (level != null) update(level, position);
        if (!observers.isEmpty()) session.present();
        persistenceDirty = true;
        if (!before.equals(interactionContext()) || action.equals("confirm"))
            epoch = EPOCHS.incrementAndGet();
    }

    @Override
    public boolean consumePersistenceDirty() {
        boolean dirty = persistenceDirty;
        persistenceDirty = false;
        return dirty;
    }

    public CompoundTag snapshot(ServerPlayer player) {
        var t = new CompoundTag();
        t.putString("View", JSON.toJson(session.view()));
        return t;
    }

    public CompoundTag save() {
        var t = new CompoundTag();
        t.putByteArray("RadioSession", JSON.toJson(session).getBytes(StandardCharsets.UTF_8));
        return t;
    }

    public Status status() {
        var info = session.view().radio();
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
        if (tag == null || !tag.contains("View", Tag.TAG_STRING)) return CirSession.View.empty();
        String raw = tag.getString("View");
        if (raw.isBlank()) return CirSession.View.empty();
        try {
            var parsed = JSON.fromJson(raw, CirSession.View.class);
            return parsed != null ? parsed : CirSession.View.empty();
        } catch (com.google.gson.JsonParseException ignored) {
            return CirSession.View.empty();
        }
    }
}
