package cn.kycraft.kuayue.signage.data;

import net.minecraft.nbt.CompoundTag;

import java.util.Set;

/**
 * Immutable-friendly data model for a laquered board (水牌) attached to a train panel.
 */
public final class LaqueredBoardData {

    public static final int DEFAULT_COLOR = 0xE82E18;
    public static final float DEFAULT_ALPHA = 1.0f;
    public static final String DEFAULT_IMAGE_TYPE = "default";
    public static final int MAX_STRING_LENGTH = 100;
    public static final float MAX_OFFSET_ABS = 10.0f;

    public static final Set<String> ALLOWED_FIELDS = Set.of(
            "color", "alpha", "offset_x", "offset_y", "image_type",
            "left_top", "left_bottom", "right_top", "right_bottom",
            "train_number", "left_train_level", "right_train_level"
    );

    private String leftTop = "上海";
    private String leftBottom = "SHANGHAI";
    private String rightTop = "北京";
    private String rightBottom = "BEIJING";
    private String trainNumber = "1462/1";
    private String leftTrainLevel = "普";
    private String rightTrainLevel = "快";
    private String imageType = DEFAULT_IMAGE_TYPE;
    private int color = DEFAULT_COLOR;
    private float alpha = DEFAULT_ALPHA;
    private float offsetX = 0.0f;
    private float offsetY = 0.0f;

    public static LaqueredBoardData createDefault() {
        return new LaqueredBoardData();
    }

    public static LaqueredBoardData fromTag(CompoundTag tag) {
        LaqueredBoardData data = createDefault();
        if (tag == null) {
            return data;
        }
        if (tag.contains("left_top", CompoundTag.TAG_STRING)) data.leftTop = tag.getString("left_top");
        if (tag.contains("left_bottom", CompoundTag.TAG_STRING)) data.leftBottom = tag.getString("left_bottom");
        if (tag.contains("right_top", CompoundTag.TAG_STRING)) data.rightTop = tag.getString("right_top");
        if (tag.contains("right_bottom", CompoundTag.TAG_STRING)) data.rightBottom = tag.getString("right_bottom");
        if (tag.contains("train_number", CompoundTag.TAG_STRING)) data.trainNumber = tag.getString("train_number");
        if (tag.contains("left_train_level", CompoundTag.TAG_STRING)) data.leftTrainLevel = tag.getString("left_train_level");
        if (tag.contains("right_train_level", CompoundTag.TAG_STRING)) data.rightTrainLevel = tag.getString("right_train_level");
        if (tag.contains("image_type", CompoundTag.TAG_STRING)) data.imageType = tag.getString("image_type");
        if (tag.contains("color", CompoundTag.TAG_INT)) data.color = tag.getInt("color");
        if (tag.contains("alpha", CompoundTag.TAG_FLOAT)) data.alpha = tag.getFloat("alpha");
        if (tag.contains("offset_x", CompoundTag.TAG_FLOAT)) data.offsetX = tag.getFloat("offset_x");
        if (tag.contains("offset_y", CompoundTag.TAG_FLOAT)) data.offsetY = tag.getFloat("offset_y");
        return data;
    }

    public CompoundTag toTag() {
        CompoundTag tag = new CompoundTag();
        tag.putString("left_top", leftTop);
        tag.putString("left_bottom", leftBottom);
        tag.putString("right_top", rightTop);
        tag.putString("right_bottom", rightBottom);
        tag.putString("train_number", trainNumber);
        tag.putString("left_train_level", leftTrainLevel);
        tag.putString("right_train_level", rightTrainLevel);
        tag.putString("image_type", imageType);
        tag.putInt("color", color);
        tag.putFloat("alpha", alpha);
        tag.putFloat("offset_x", offsetX);
        tag.putFloat("offset_y", offsetY);
        return tag;
    }

    public void mirrorEndpoints() {
        String tmpTop = leftTop;
        String tmpBottom = leftBottom;
        leftTop = rightTop;
        leftBottom = rightBottom;
        rightTop = tmpTop;
        rightBottom = tmpBottom;
    }

    public static boolean isValidTag(CompoundTag dataTag) {
        if (dataTag == null) {
            return false;
        }
        for (String key : dataTag.getAllKeys()) {
            if (!ALLOWED_FIELDS.contains(key)) {
                return false;
            }
        }
        if (dataTag.contains("color")) {
            if (!dataTag.contains("color", CompoundTag.TAG_INT)) return false;
            int c = dataTag.getInt("color");
            if (c < 0 || c > 0xFFFFFF) return false;
        }
        if (dataTag.contains("alpha")) {
            if (!dataTag.contains("alpha", CompoundTag.TAG_FLOAT)) return false;
            float a = dataTag.getFloat("alpha");
            if (!Float.isFinite(a) || a < 0.0f || a > 1.0f) return false;
        }
        if (dataTag.contains("offset_x")) {
            if (!dataTag.contains("offset_x", CompoundTag.TAG_FLOAT)) return false;
            float ox = dataTag.getFloat("offset_x");
            if (!Float.isFinite(ox) || Math.abs(ox) > MAX_OFFSET_ABS) return false;
        }
        if (dataTag.contains("offset_y")) {
            if (!dataTag.contains("offset_y", CompoundTag.TAG_FLOAT)) return false;
            float oy = dataTag.getFloat("offset_y");
            if (!Float.isFinite(oy) || Math.abs(oy) > MAX_OFFSET_ABS) return false;
        }
        return isValidString(dataTag, "left_top")
                && isValidString(dataTag, "left_bottom")
                && isValidString(dataTag, "right_top")
                && isValidString(dataTag, "right_bottom")
                && isValidString(dataTag, "train_number")
                && isValidString(dataTag, "left_train_level")
                && isValidString(dataTag, "right_train_level")
                && isValidString(dataTag, "image_type");
    }

    private static boolean isValidString(CompoundTag tag, String key) {
        if (!tag.contains(key)) return true;
        if (!tag.contains(key, CompoundTag.TAG_STRING)) return false;
        return tag.getString(key).length() <= MAX_STRING_LENGTH;
    }

    public String getLeftTop() { return leftTop; }
    public void setLeftTop(String leftTop) { this.leftTop = leftTop; }

    public String getLeftBottom() { return leftBottom; }
    public void setLeftBottom(String leftBottom) { this.leftBottom = leftBottom; }

    public String getRightTop() { return rightTop; }
    public void setRightTop(String rightTop) { this.rightTop = rightTop; }

    public String getRightBottom() { return rightBottom; }
    public void setRightBottom(String rightBottom) { this.rightBottom = rightBottom; }

    public String getTrainNumber() { return trainNumber; }
    public void setTrainNumber(String trainNumber) { this.trainNumber = trainNumber; }

    public String getLeftTrainLevel() { return leftTrainLevel; }
    public void setLeftTrainLevel(String leftTrainLevel) { this.leftTrainLevel = leftTrainLevel; }

    public String getRightTrainLevel() { return rightTrainLevel; }
    public void setRightTrainLevel(String rightTrainLevel) { this.rightTrainLevel = rightTrainLevel; }

    public String getImageType() { return imageType; }
    public void setImageType(String imageType) { this.imageType = imageType; }

    public int getColor() { return color; }
    public void setColor(int color) { this.color = color & 0xFFFFFF; }

    public float getAlpha() { return alpha; }
    public void setAlpha(float alpha) { this.alpha = alpha; }

    public float getOffsetX() { return offsetX; }
    public void setOffsetX(float offsetX) { this.offsetX = offsetX; }

    public float getOffsetY() { return offsetY; }
    public void setOffsetY(float offsetY) { this.offsetY = offsetY; }
}
