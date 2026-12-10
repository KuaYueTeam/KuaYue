package cn.kycraft.kuayue.signage.data;

import net.minecraft.nbt.CompoundTag;

import java.util.Set;

/**
 * Data model for carriage type signage ({@code EditType.TYPE}), e.g. 硬座车 / YINGZUOCHE / YZ / 25B / 345676.
 */
public final class CarriageTypeSignData {

    public static final int DEFAULT_COLOR = 0xFFFF00;
    public static final int MAX_STRING_LENGTH = 100;
    public static final float MAX_OFFSET_ABS = 10.0f;

    public static final Set<String> ALLOWED_FIELDS = Set.of(
            "color", "data0", "data1", "data2", "data3", "data4", "revert", "offset_x", "offset_y"
    );

    private final String[] fields = {"硬座车", "YINGZUOCHE", "YZ", "25B", "345676"};
    private int color = DEFAULT_COLOR;
    private boolean revert = false;
    private float offsetX = 0.0f;
    private float offsetY = 0.0f;

    public static CarriageTypeSignData createDefault() {
        return new CarriageTypeSignData();
    }

    public static CarriageTypeSignData fromTag(CompoundTag tag) {
        CarriageTypeSignData data = createDefault();
        if (tag == null) {
            return data;
        }
        for (int i = 0; i < 5; i++) {
            String key = "data" + i;
            if (tag.contains(key, CompoundTag.TAG_STRING)) {
                data.fields[i] = tag.getString(key);
            }
        }
        if (tag.contains("color", CompoundTag.TAG_INT)) data.color = tag.getInt("color");
        if (tag.contains("revert", CompoundTag.TAG_BYTE)) data.revert = tag.getBoolean("revert");
        if (tag.contains("offset_x", CompoundTag.TAG_FLOAT)) data.offsetX = tag.getFloat("offset_x");
        if (tag.contains("offset_y", CompoundTag.TAG_FLOAT)) data.offsetY = tag.getFloat("offset_y");
        return data;
    }

    public CompoundTag toTag() {
        CompoundTag tag = new CompoundTag();
        for (int i = 0; i < 5; i++) {
            tag.putString("data" + i, fields[i] == null ? "" : fields[i]);
        }
        tag.putInt("color", color & 0xFFFFFF);
        tag.putBoolean("revert", revert);
        tag.putFloat("offset_x", offsetX);
        tag.putFloat("offset_y", offsetY);
        return tag;
    }

    public static boolean isValidTag(CompoundTag tag) {
        if (tag == null) return false;
        for (String key : tag.getAllKeys()) {
            if (!ALLOWED_FIELDS.contains(key)) return false;
        }
        if (tag.contains("color")) {
            if (!tag.contains("color", CompoundTag.TAG_INT)) return false;
            int c = tag.getInt("color");
            if (c < 0 || c > 0xFFFFFF) return false;
        }
        for (int i = 0; i < 5; i++) {
            String key = "data" + i;
            if (tag.contains(key)) {
                if (!tag.contains(key, CompoundTag.TAG_STRING)) return false;
                if (tag.getString(key).length() > MAX_STRING_LENGTH) return false;
            }
        }
        if (tag.contains("revert")) {
            if (!tag.contains("revert", CompoundTag.TAG_BYTE)) return false;
            byte b = tag.getByte("revert");
            if (b != 0 && b != 1) return false;
        }
        if (tag.contains("offset_x")) {
            if (!tag.contains("offset_x", CompoundTag.TAG_FLOAT)) return false;
            float ox = tag.getFloat("offset_x");
            if (!Float.isFinite(ox) || Math.abs(ox) > MAX_OFFSET_ABS) return false;
        }
        if (tag.contains("offset_y")) {
            if (!tag.contains("offset_y", CompoundTag.TAG_FLOAT)) return false;
            float oy = tag.getFloat("offset_y");
            if (!Float.isFinite(oy) || Math.abs(oy) > MAX_OFFSET_ABS) return false;
        }
        return true;
    }

    public String getField(int index) { return fields[index]; }
    public void setField(int index, String value) { fields[index] = value == null ? "" : value; }

    public int getColor() { return color; }
    public void setColor(int color) { this.color = color & 0xFFFFFF; }

    public boolean isRevert() { return revert; }
    public void setRevert(boolean revert) { this.revert = revert; }

    public float getOffsetX() { return offsetX; }
    public void setOffsetX(float offsetX) { this.offsetX = offsetX; }

    public float getOffsetY() { return offsetY; }
    public void setOffsetY(float offsetY) { this.offsetY = offsetY; }
}
