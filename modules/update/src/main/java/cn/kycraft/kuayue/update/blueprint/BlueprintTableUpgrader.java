package cn.kycraft.kuayue.update.blueprint;

import cn.kycraft.kuayue.content.tech_tree.NodeLocation;
import cn.kycraft.kuayue.update.DataModelUpgrader;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.List;

/**
 * Upgrades KuaYue 1.0 {@code BlueprintBlockEntity} NBT (13-slot {@code content} container)
 * into KuaYue 2.0 {@code BlueprintTableBlockEntity} NBT ({@code selected_group}), while
 * extracting and upgrading any stored items so players do not lose items on world upgrade.
 */
public final class BlueprintTableUpgrader
        implements DataModelUpgrader<CompoundTag, BlueprintTableUpgrader.UpgradeResult> {

    public static final String ID = "kuayue:v1_blueprint_table_to_v2";
    public static final String TAG_SELECTED_GROUP = "selected_group";
    public static final String LEGACY_TAG_CONTENT = "content";

    public record UpgradeResult(CompoundTag tableBlockEntityTag, List<CompoundTag> extractedItemTags) {}

    private final BlueprintItemStackUpgrader itemUpgrader = new BlueprintItemStackUpgrader();

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String description() {
        return "Upgrades KuaYue 1.0 BlueprintBlockEntity NBT into 2.0 BlueprintTableBlockEntity format and extracts stored items.";
    }

    public BlueprintItemStackUpgrader itemUpgrader() {
        return itemUpgrader;
    }

    @Override
    public UpgradeResult upgrade(CompoundTag legacyBeTag) {
        CompoundTag upgradedBe = legacyBeTag.copy();
        List<CompoundTag> extractedItems = new ArrayList<>();
        String inferredGroup = upgradedBe.contains(TAG_SELECTED_GROUP, Tag.TAG_STRING)
                ? upgradedBe.getString(TAG_SELECTED_GROUP)
                : "";

        if (legacyBeTag.contains(LEGACY_TAG_CONTENT, Tag.TAG_COMPOUND)) {
            CompoundTag contentTag = legacyBeTag.getCompound(LEGACY_TAG_CONTENT);
            for (String slotKey : contentTag.getAllKeys()) {
                if (!contentTag.contains(slotKey, Tag.TAG_COMPOUND)) {
                    continue;
                }
                CompoundTag rawItem = contentTag.getCompound(slotKey);
                if (rawItem.isEmpty()) {
                    continue;
                }
                CompoundTag upgradedItem = itemUpgrader.upgrade(rawItem);
                extractedItems.add(upgradedItem);
                if (inferredGroup.isEmpty()) {
                    NodeLocation loc = itemUpgrader.extractNodeLocation(upgradedItem);
                    if (loc != null) {
                        inferredGroup = loc.groupId().toString();
                    }
                }
            }
            upgradedBe.remove(LEGACY_TAG_CONTENT);
        }

        upgradedBe.putString(TAG_SELECTED_GROUP, inferredGroup);
        return new UpgradeResult(upgradedBe, List.copyOf(extractedItems));
    }
}
