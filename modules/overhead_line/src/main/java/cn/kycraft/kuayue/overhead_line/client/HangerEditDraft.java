package cn.kycraft.kuayue.overhead_line.client;

import cn.kycraft.kuayue.overhead_line.block.support.HangerAdjustment;
import net.minecraft.resources.ResourceLocation;

import java.util.Objects;

/** Private editor values. Only beginSave captures a value allowed to leave the preview. */
public final class HangerEditDraft {
    public record Value(ResourceLocation variant, HangerAdjustment adjustment) {
        public Value { Objects.requireNonNull(variant); Objects.requireNonNull(adjustment); }
    }
    public record Save(int revision, Value value) {}

    private Value current;
    private Value confirmed;
    private Save pending;
    private int revision;
    private long changes;
    private long savedChanges;
    private boolean closed;

    public HangerEditDraft(ResourceLocation variant, HangerAdjustment adjustment) {
        current = confirmed = new Value(variant, adjustment);
    }
    public Value current() { return current; }
    public Value confirmed() { return confirmed; }
    public boolean dirty() { return !current.equals(confirmed); }
    public boolean saving() { return pending != null; }
    public boolean closed() { return closed; }

    public void change(ResourceLocation variant, HangerAdjustment adjustment) {
        if (closed) return;
        Value next = new Value(variant, adjustment);
        if (!current.equals(next)) { current = next; changes++; }
    }

    /** No queued or automatic save: a second press while waiting cannot cause a second write. */
    public Save beginSave() {
        if (closed || pending != null || !dirty()) return null;
        savedChanges = changes;
        pending = new Save(++revision, current);
        return pending;
    }

    public void sendFailed() { pending = null; }

    /** A reply updates the saved baseline without replacing edits made after the Save press. */
    public boolean acknowledge(int replyRevision, ResourceLocation variant, HangerAdjustment adjustment,
                               boolean accepted) {
        if (closed || pending == null || pending.revision() != replyRevision) return false;
        confirmed = new Value(variant, adjustment);
        if (accepted && changes == savedChanges) current = confirmed;
        pending = null;
        return true;
    }

    /** Closing only cancels the draft. A save already explicitly sent retains its own snapshot. */
    public int close() {
        if (closed) return -1;
        closed = true;
        pending = null;
        current = confirmed;
        return ++revision;
    }
}
