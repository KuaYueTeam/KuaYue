package cn.kycraft.kuayue.driving;

import net.minecraft.nbt.CompoundTag;

/** LKJ parameters and curve state, owned exclusively by a monitoring host. */
public final class LkjState {
    public LkjSettings settings = new LkjSettings();
    public final LkjCurveState lkjCurve = new LkjCurveState();

    public CompoundTag save() {
        var tag = new CompoundTag();
        for (var field : LkjSettings.Field.values())
            tag.putString(field.name(), settings.get(field));
        return tag;
    }

    public static LkjState read(CompoundTag tag) {
        var state = new LkjState();
        for (var field : LkjSettings.Field.values())
            state.settings.set(field, tag.getString(field.name()));
        return state;
    }
}
