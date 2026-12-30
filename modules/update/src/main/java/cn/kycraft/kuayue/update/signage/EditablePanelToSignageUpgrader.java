package cn.kycraft.kuayue.update.signage;

import cn.kycraft.kuayue.parts.core.panel.signage.PanelSignage;
import cn.kycraft.kuayue.signage.data.CarriageTypeSignData;
import cn.kycraft.kuayue.signage.data.LaqueredBoardData;
import cn.kycraft.kuayue.signage.data.SimpleSignData;
import cn.kycraft.kuayue.spi.signage.SignageDocument;
import cn.kycraft.kuayue.spi.signage.SignageTypes;
import cn.kycraft.kuayue.update.DataModelUpgrader;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * Upgrades KuaYue 1.0 {@code EditablePanelEntity} NBT into KuaYue 2.0
 * {@link PanelSignage} NBT ({@code signage_type} + normalized {@code data}).
 */
public final class EditablePanelToSignageUpgrader
        implements DataModelUpgrader<CompoundTag, CompoundTag> {

    public static final String ID = "kuayue:v1_editable_panel_to_signage";

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String description() {
        return "Upgrades KuaYue 1.0 EditablePanelEntity NBT into KuaYue 2.0 PanelSignage format.";
    }

    @Override
    public CompoundTag upgrade(CompoundTag legacyBeTag) {
        return upgrade(legacyBeTag, null);
    }

    /**
     * Upgrades a 1.0 {@code EditablePanelEntity} tag with an optional explicit 1.0 {@code edit_type}
     * hint ({@code LAQUERED}, {@code TYPE}, {@code SPEED}, {@code NUM}).
     */
    public CompoundTag upgrade(CompoundTag legacyBeTag, @Nullable String editTypeHint) {
        CompoundTag result = legacyBeTag.copy();
        SignageDocument document = readDocument(legacyBeTag, editTypeHint);
        if (document != null) {
            result.remove("edit_type");
            result.putString(PanelSignage.TAG_SIGNAGE_TYPE, document.typeId().toString());
            result.put(PanelSignage.TAG_DATA, document.data());
        }
        return result;
    }

    /** Reads legacy panel data on world load and Create disassembly without changing the input tag. */
    public @Nullable SignageDocument readDocument(CompoundTag tag) {
        return readDocument(tag, null);
    }

    private static @Nullable SignageDocument readDocument(CompoundTag tag, @Nullable String hint) {
        CompoundTag data = tag.contains(PanelSignage.TAG_DATA, Tag.TAG_COMPOUND)
                ? tag.getCompound(PanelSignage.TAG_DATA)
                : tag;
        ResourceLocation type = resolveSignageType(tag, data, hint);
        return type == null ? null : new SignageDocument(type, normalizeData(type, data));
    }

    private static @Nullable ResourceLocation resolveSignageType(
            CompoundTag beTag,
            CompoundTag dataTag,
            @Nullable String editTypeHint
    ) {
        String hint = editTypeHint;
        if ((hint == null || hint.isEmpty()) && beTag.contains("edit_type", Tag.TAG_STRING)) {
            hint = beTag.getString("edit_type");
        }
        if (hint != null && !hint.isEmpty()) {
            return switch (hint.toUpperCase(Locale.ROOT)) {
                case "LAQUERED", "LAQUERED_BOARD" -> SignageTypes.LAQUERED_BOARD;
                case "TYPE", "CARRIAGE_TYPE" -> SignageTypes.CARRIAGE_TYPE;
                case "SPEED", "SPEED_SIGN" -> SignageTypes.SPEED_SIGN;
                case "NUM", "CARRIAGE_NUMBER" -> SignageTypes.CARRIAGE_NUMBER;
                default -> null;
            };
        }
        // Heuristic inference from 1.0 data fields when edit_type is not stored in NBT.
        if (dataTag.contains("train_number") || dataTag.contains("left_top") || dataTag.contains("right_top")) {
            return SignageTypes.LAQUERED_BOARD;
        }
        if (dataTag.contains("data0") || dataTag.contains("data1") || dataTag.contains("data2")) {
            return SignageTypes.CARRIAGE_TYPE;
        }
        if (dataTag.contains("content")) {
            String content = dataTag.getString("content");
            return content.toLowerCase(Locale.ROOT).contains("km") ? SignageTypes.SPEED_SIGN : SignageTypes.CARRIAGE_NUMBER;
        }
        return null;
    }

    private static CompoundTag normalizeData(@Nullable ResourceLocation signageType, CompoundTag legacyData) {
        if (SignageTypes.LAQUERED_BOARD.equals(signageType)) {
            LaqueredBoardData board = LaqueredBoardData.fromTag(legacyData);
            board.setColor(clampColor(board.getColor()));
            board.setAlpha(clampAlpha(board.getAlpha()));
            board.setOffsetX(clampOffset(board.getOffsetX()));
            board.setOffsetY(clampOffset(board.getOffsetY()));
            return board.toTag();
        }
        if (SignageTypes.CARRIAGE_TYPE.equals(signageType)) {
            CarriageTypeSignData sign = CarriageTypeSignData.fromTag(legacyData);
            sign.setColor(clampColor(sign.getColor()));
            sign.setOffsetX(clampOffset(sign.getOffsetX()));
            sign.setOffsetY(clampOffset(sign.getOffsetY()));
            return sign.toTag();
        }
        if (SignageTypes.SPEED_SIGN.equals(signageType)) {
            SimpleSignData sign = SimpleSignData.fromTag(legacyData, SimpleSignData.createDefaultSpeed());
            sign.setColor(clampColor(sign.getColor()));
            sign.setOffsetX(clampOffset(sign.getOffsetX()));
            sign.setOffsetY(clampOffset(sign.getOffsetY()));
            return sign.toTag();
        }
        if (SignageTypes.CARRIAGE_NUMBER.equals(signageType)) {
            SimpleSignData sign = SimpleSignData.fromTag(legacyData, SimpleSignData.createDefaultNum());
            sign.setColor(clampColor(sign.getColor()));
            sign.setOffsetX(clampOffset(sign.getOffsetX()));
            sign.setOffsetY(clampOffset(sign.getOffsetY()));
            return sign.toTag();
        }
        return legacyData.copy();
    }

    private static int clampColor(int color) {
        return color & 0xFFFFFF;
    }

    private static float clampAlpha(float alpha) {
        if (!Float.isFinite(alpha)) {
            return LaqueredBoardData.DEFAULT_ALPHA;
        }
        return Math.max(0.0f, Math.min(1.0f, alpha));
    }

    private static float clampOffset(float offset) {
        if (!Float.isFinite(offset)) {
            return 0.0f;
        }
        return Math.max(-LaqueredBoardData.MAX_OFFSET_ABS, Math.min(LaqueredBoardData.MAX_OFFSET_ABS, offset));
    }
}
