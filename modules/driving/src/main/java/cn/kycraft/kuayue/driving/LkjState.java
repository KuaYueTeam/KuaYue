package cn.kycraft.kuayue.driving;

import net.minecraft.nbt.CompoundTag;

/** LKJ parameters and curve state, owned exclusively by a monitoring host. */
public final class LkjState {
    public LkjSettings settings = new LkjSettings();
    public final LkjCurveState lkjCurve = new LkjCurveState();

    public CompoundTag save() {
        var tag = new CompoundTag();
        for (var field : LkjSettings.Field.values()) {
            String value = settings.get(field);
            // Disk uses 1/2 for down/up, independently of the zero-based menu.
            if (field == LkjSettings.Field.DIRECTION) value = value.equals("1") ? "2" : "1";
            tag.putString(field.name(), value);
        }
        return tag;
    }

    public static LkjState read(CompoundTag tag) {
        var state = new LkjState();
        for (var field : LkjSettings.Field.values()) {
            String value = tag.getString(field.name());
            if (field == LkjSettings.Field.DIRECTION) value = value.equals("2") ? "1" : "0";
            state.settings.set(field, value);
        }
        return state;
    }
}
