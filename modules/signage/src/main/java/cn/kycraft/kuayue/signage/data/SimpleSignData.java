package cn.kycraft.kuayue.signage.data;

import net.minecraft.nbt.CompoundTag;

import java.util.Set;

/**
 * Shared single-field signage data model used by {@code EditType.SPEED} (e.g. "120 km/h")
 * and {@code EditType.NUM} (e.g. "1").
 */
public final class SimpleSignData {

    public static final int DEFAULT_SPEED_COLOR = 0xFFFFFF;
    public static final int DEFAULT_NUM_COLOR = 0xE82E18;
    public static final int MAX_STRING_LENGTH = 100;
    public static final float MAX_OFFSET_ABS = 10.0f;

    public static final Set<String> ALLOWED_FIELDS = Set.of("color", "content", "offset_x", "offset_y");

    private String content;
    private int color;
    private float offsetX = 0.0f;
    private float offsetY = 0.0f;

    private SimpleSignData(String content, int color) {
        this.content = content;
        this.color = color & 0xFFFFFF;
    }

    public static SimpleSignData createDefaultSpeed() {
        return new SimpleSignData("120 km/h", DEFAULT_SPEED_COLOR);
    }

    public static SimpleSignData createDefaultNum() {
        return new SimpleSignData("1", DEFAULT_NUM_COLOR);
    }

    public static SimpleSignData fromTag(CompoundTag tag, SimpleSignData fallback) {
        SimpleSignData data = new SimpleSignData(fallback.content, fallback.color);
        if (tag == null) {
            return data;
        }
        if (tag.contains("content", CompoundTag.TAG_STRING)) data.content = tag.getString("content");
        if (tag.contains("color", CompoundTag.TAG_INT)) data.color = tag.getInt("color") & 0xFFFFFF;
        if (tag.contains("offset_x", CompoundTag.TAG_FLOAT)) data.offsetX = tag.getFloat("offset_x");
        if (tag.contains("offset_y", CompoundTag.TAG_FLOAT)) data.offsetY = tag.getFloat("offset_y");
        return data;
    }

    public CompoundTag toTag() {
        CompoundTag tag = new CompoundTag();
        tag.putString("content", content == null ? "" : content);
        tag.putInt("color", color & 0xFFFFFF);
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
        if (tag.contains("content")) {
            if (!tag.contains("content", CompoundTag.TAG_STRING)) return false;
            if (tag.getString("content").length() > MAX_STRING_LENGTH) return false;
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

    public String getContent() { return content; }
    public void setContent(String content) { this.content = content == null ? "" : content; }

    public int getColor() { return color; }
    public void setColor(int color) { this.color = color & 0xFFFFFF; }

    public float getOffsetX() { return offsetX; }
    public void setOffsetX(float offsetX) { this.offsetX = offsetX; }

    public float getOffsetY() { return offsetY; }
    public void setOffsetY(float offsetY) { this.offsetY = offsetY; }
}
