package cn.kycraft.kuayue.spi.ui;

import cn.kycraft.lattice.core.ui.SharedFields;
import net.minecraft.nbt.CompoundTag;

/** Local drafts waiting for the computer to confirm the current view. */
final class PanelEdits {
    private CompoundTag queued = new CompoundTag();
    private CompoundTag original = new CompoundTag();

    static SharedFields fields() {
        // DMIS memo text can exceed the desktop shell's standard 2048-unit limit.
        return new SharedFields(4096);
    }

    boolean stage(CompoundTag before, CompoundTag after) {
        var patch = SharedFields.changes(before, after);
        if (patch.isEmpty()) return true;
        var next = queued.copy().merge(patch);
        if (!fields().apply(next)) return false;
        for (var key : patch.getAllKeys()) {
            if (!original.contains(key) && before.contains(key)) original.put(key, before.get(key).copy());
        }
        queued = next;
        return true;
    }

    boolean isEmpty() { return queued.isEmpty(); }

    CompoundTag take() {
        var next = queued;
        queued = new CompoundTag();
        return next;
    }

    // A rejected first edit has no field in the server snapshot yet. Restore its local
    // default. Always prefer the server's values, including concurrent edits by others.
    CompoundTag confirm(CompoundTag snapshot) {
        if (!queued.isEmpty()) return snapshot;
        var view = original.merge(snapshot);
        original = new CompoundTag();
        return view;
    }
}
