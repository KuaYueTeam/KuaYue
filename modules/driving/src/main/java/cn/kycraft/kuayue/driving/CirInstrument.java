package cn.kycraft.kuayue.driving;

import com.google.gson.Gson;

import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerPlayer;

import java.util.UUID;

/** Radio actions, configuration and synchronization belong to this item. */
public final class CirInstrument implements InstrumentRuntime {
    private static final Gson JSON = new Gson();
    private final CirSession session;
    private long epoch;
    private boolean persistenceDirty;

    public CirInstrument(UUID id, CompoundTag data) {
        session =
                data.contains("Session")
                        ? JSON.fromJson(data.getString("Session"), CirSession.class)
                        : new CirSession();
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
        else session.key(action);
        persistenceDirty = true;
        if (!before.equals(interactionContext()) || action.equals("confirm")) epoch++;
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
        t.putString("Session", JSON.toJson(session));
        return t;
    }

    public Status status() {
        return new Status(Lamp.READY, "CIR", Long.MIN_VALUE);
    }

    public static CirSession.View view(CompoundTag tag) {
        return JSON.fromJson(tag.getString("View"), CirSession.View.class);
    }
}
