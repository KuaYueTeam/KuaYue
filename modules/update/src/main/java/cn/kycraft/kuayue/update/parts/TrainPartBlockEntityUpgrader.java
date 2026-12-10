package cn.kycraft.kuayue.update.parts;

import cn.kycraft.kuayue.update.DataModelUpgrader;
import cn.kycraft.kuayue.update.signage.EditablePanelToSignageUpgrader;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * Dispatcher for upgrading KuaYue 1.0 train-part BlockEntity NBT tags into KuaYue 2.0 format.
 * Handles editable signage panels, pantographs, and company train companion block entities.
 */
public final class TrainPartBlockEntityUpgrader
        implements DataModelUpgrader<CompoundTag, CompoundTag> {

    public static final String ID = "kuayue:v1_train_part_block_entities";

    public static final String LEGACY_EDITABLE_PANEL_ID = "kuayue:editable_panel_entity";
    public static final String LEGACY_PANTOGRAPH_ID = "kuayue:hxd3d_pantograph_entity";
    public static final String LEGACY_COMPANY_TRAIN_ID = "kuayue:company_train_block_entity";

    private final EditablePanelToSignageUpgrader signageUpgrader = new EditablePanelToSignageUpgrader();

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String description() {
        return "Upgrades KuaYue 1.0 train-part BlockEntity NBT (editable panels, pantographs, company panels) to 2.0.";
    }

    @Override
    public CompoundTag upgrade(CompoundTag legacyBeTag) {
        String id = legacyBeTag.getString("id");
        if (LEGACY_EDITABLE_PANEL_ID.equals(id)) {
            return signageUpgrader.upgrade(legacyBeTag);
        }
        if (LEGACY_PANTOGRAPH_ID.equals(id)) {
            return upgradePantograph(legacyBeTag);
        }
        if (LEGACY_COMPANY_TRAIN_ID.equals(id)) {
            return upgradeCompanyTrain(legacyBeTag);
        }
        return legacyBeTag.copy();
    }

    public EditablePanelToSignageUpgrader signageUpgrader() {
        return signageUpgrader;
    }

    /**
     * Normalizes 1.0 {@code SingleArmPantographBlockEntity} NBT ({@code open}, {@code trans_y}).
     */
    public CompoundTag upgradePantograph(CompoundTag legacyTag) {
        CompoundTag result = legacyTag.copy();
        boolean open = legacyTag.contains("open", Tag.TAG_BYTE) && legacyTag.getBoolean("open");
        double transY = legacyTag.contains("trans_y", Tag.TAG_DOUBLE) ? legacyTag.getDouble("trans_y") : -0.5d;
        if (!Double.isFinite(transY)) {
            transY = -0.5d;
        }
        result.putBoolean("open", open);
        result.putDouble("trans_y", transY);
        return result;
    }

    /**
     * Normalizes 1.0 {@code CompanyTrainBlockEntity} NBT ({@code px}, {@code py}, {@code pz}, {@code direction}).
     */
    public CompoundTag upgradeCompanyTrain(CompoundTag legacyTag) {
        CompoundTag result = legacyTag.copy();
        result.putInt("px", legacyTag.getInt("px"));
        result.putInt("py", legacyTag.getInt("py"));
        result.putInt("pz", legacyTag.getInt("pz"));
        if (!legacyTag.contains("direction", Tag.TAG_STRING) || legacyTag.getString("direction").isEmpty()) {
            result.putString("direction", Direction.EAST.name());
        }
        return result;
    }
}
