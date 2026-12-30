package cn.kycraft.kuayue.coupling.attachment;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

import java.util.*;

/** One fitting on its own support. A mate is accepted only if it names us back. */
public final class EndPort {
    private final UUID id;
    private final TrainLine line;
    private UUID mate;
    private boolean open;
    private boolean lid;

    public enum Flow {
        STILL,
        IN,
        OUT
    }

    // Local to the last exchange. Never persist an arrow across assembly or reloading.
    private Flow flow = Flow.STILL;

    public Flow flow() {
        return flow;
    }

    public void recordTransfer(double receivedPV) {
        // Near equilibrium round-off at the two ends must not keep the arrows lit.
        flow = Math.abs(receivedPV) < 1e-7 ? Flow.STILL : receivedPV > 0 ? Flow.IN : Flow.OUT;
    }

    // Exactly one end owns the recoverable item for the current link, irrespective of carriage order.
    private boolean installedCable;
    // Unsettled cables owed from earlier broken/orphaned links when no drop point was available.
    private int pendingRefundCables;

    public boolean exposed() {
        return line.electrical() ? lid || mate != null : open;
    }

    public void toggleLid() {
        if (line.electrical() && mate == null) lid = !lid;
    }

    public void installCable(EndPort peer, boolean consumed) {
        if (!line.electrical() || !lid || mate != null)
            throw new IllegalStateException("插座未打开或已有线缆");
        if (installedCable) {
            pendingRefundCables++;
            installedCable = false;
        }
        toggle(peer);
        lid = peer.lid = true;
        installedCable = consumed;
    }

    /** Returns whether this port currently holds a recoverable cable for its active connection. */
    public boolean hasInstalledCable() {
        return installedCable;
    }

    /** Returns the number of unsettled refundable cables owed from earlier detached connections. */
    public int pendingRefundCables() {
        return pendingRefundCables;
    }

    /** Consumes and returns the active connection's recoverable cable flag. */
    public boolean takeCable() {
        boolean paid = installedCable;
        installedCable = false;
        return paid;
    }

    /** Consumes and returns any pending unsettled refund cable count. */
    public int takePendingRefundCables() {
        int owed = pendingRefundCables;
        pendingRefundCables = 0;
        return owed;
    }

    /** Consumes and returns the total recoverable cables (active link + any pending unsettled refunds). */
    public int drainRefundableCables() {
        return (takeCable() ? 1 : 0) + takePendingRefundCables();
    }

    public EndPort(TrainLine line) {
        this(line, UUID.randomUUID(), null, true);
    }

    private EndPort(TrainLine line, UUID id, UUID mate, boolean open) {
        this.line = Objects.requireNonNull(line);
        this.id = Objects.requireNonNull(id);
        this.mate = mate;
        this.open = open;
    }

    public UUID id() {
        return id;
    }

    public UUID mate() {
        return mate;
    }

    public TrainLine line() {
        return line;
    }

    public boolean open() {
        return open;
    }

    public void toggleValve() {
        if (line.valve()) {
            open = !open;
            flow = Flow.STILL;
        }
    }

    /**
     * Breaks this port's mate reference. If an unsettled paid cable is still attached, its refund
     * right is moved into {@link #pendingRefundCables()} so it is persisted and cannot be overwritten
     * by a subsequent connection before settlement.
     */
    public void detach() {
        flow = Flow.STILL;
        mate = null;
        if (installedCable) {
            installedCable = false;
            pendingRefundCables++;
        }
    }

    public boolean coupled(EndPort other) {
        return other != null
                && line.fits(other.line)
                && other.id.equals(mate)
                && id.equals(other.mate);
    }

    public boolean passes(EndPort other) {
        return coupled(other) && open && other.open && (line.valve() || line.equals(other.line));
    }

    public void toggle(EndPort other) {
        if (other == null || !line.fits(other.line) || id.equals(other.id))
            throw new IllegalArgumentException("接口类型或身份不匹配");
        if (coupled(other)) {
            detach();
            other.detach();
        } else {
            if (mate != null || other.mate != null) throw new IllegalStateException("接口已接合");
            flow = other.flow = Flow.STILL;
            mate = other.id;
            other.mate = id;
        }
    }

    public CompoundTag save() {
        var t = new CompoundTag();
        t.putString("Line", line.id().toString());
        t.putUUID("Id", id);
        if (mate != null) t.putUUID("Mate", mate);
        t.putBoolean("Open", open);
        if (lid) t.putBoolean("Lid", true);
        if (installedCable) t.putBoolean("Cable", true);
        if (pendingRefundCables > 0) t.putInt("PendingCables", pendingRefundCables);
        return t;
    }

    public static EndPort read(CompoundTag t) {
        TrainLine type = TrainLine.get(ResourceLocation.tryParse(t.getString("Line")));
        if (type == null || !t.hasUUID("Id")) return null;
        var result =
                new EndPort(
                        type,
                        t.getUUID("Id"),
                        t.hasUUID("Mate") ? t.getUUID("Mate") : null,
                        !type.valve() || t.getBoolean("Open"));
        result.lid = type.electrical() && t.getBoolean("Lid");
        result.installedCable = type.electrical() && t.getBoolean("Cable");
        result.pendingRefundCables =
                type.electrical() ? Math.max(0, t.getInt("PendingCables")) : 0;
        return result;
    }
}
