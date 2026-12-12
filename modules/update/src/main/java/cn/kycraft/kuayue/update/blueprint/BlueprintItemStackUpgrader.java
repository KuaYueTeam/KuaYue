package cn.kycraft.kuayue.update.blueprint;

import cn.kycraft.kuayue.content.tech_tree.NodeLocation;
import cn.kycraft.kuayue.update.DataModelUpgrader;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

/**
 * Upgrades KuaYue 1.0 (1.20.1) blueprint ItemStack NBT ({@code id}, {@code Count}, {@code tag})
 * into KuaYue 2.0 (1.21.1) DataComponents ItemStack NBT ({@code id}, {@code count},
 * {@code components."minecraft:custom_data"}).
 */
public final class BlueprintItemStackUpgrader
        implements DataModelUpgrader<CompoundTag, CompoundTag> {

    public static final String ID = "kuayue:v1_blueprint_item_to_components";
    public static final String TAG_COMPONENTS = "components";
    public static final String COMPONENT_CUSTOM_DATA = "minecraft:custom_data";
    public static final String TAG_NODE = "node";

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String description() {
        return "Upgrades KuaYue 1.0 blueprint ItemStack NBT into 1.21.1 DataComponents format.";
    }

    @Override
    public CompoundTag upgrade(CompoundTag legacyStackTag) {
        CompoundTag result = new CompoundTag();
        if (legacyStackTag.contains("id", Tag.TAG_STRING)) {
            result.putString("id", legacyStackTag.getString("id"));
        }
        int count = legacyStackTag.contains("count", Tag.TAG_INT)
                ? legacyStackTag.getInt("count")
                : (legacyStackTag.contains("Count", Tag.TAG_ANY_NUMERIC) ? legacyStackTag.getByte("Count") & 0xFF : 1);
        result.putInt("count", Math.max(1, count));

        CompoundTag components = legacyStackTag.contains(TAG_COMPONENTS, Tag.TAG_COMPOUND)
                ? legacyStackTag.getCompound(TAG_COMPONENTS).copy()
                : new CompoundTag();

        if (legacyStackTag.contains("tag", Tag.TAG_COMPOUND)) {
            CompoundTag legacyCustomTag = legacyStackTag.getCompound("tag").copy();
            CompoundTag customData = components.contains(COMPONENT_CUSTOM_DATA, Tag.TAG_COMPOUND)
                    ? components.getCompound(COMPONENT_CUSTOM_DATA).copy()
                    : new CompoundTag();
            for (String key : legacyCustomTag.getAllKeys()) {
                Tag value = legacyCustomTag.get(key);
                if (value != null && !customData.contains(key)) {
                    customData.put(key, value.copy());
                }
            }
            if (!customData.isEmpty()) {
                components.put(COMPONENT_CUSTOM_DATA, customData);
            }
        }

        if (!components.isEmpty()) {
            result.put(TAG_COMPONENTS, components);
        }
        return result;
    }

    /**
     * Extracts and validates the tech-tree {@link NodeLocation} from either a 1.0 ({@code tag.node})
     * or 2.0 ({@code components."minecraft:custom_data".node}) blueprint ItemStack tag.
     */
    public @Nullable NodeLocation extractNodeLocation(CompoundTag stackTag) {
        String raw = null;
        if (stackTag.contains(TAG_COMPONENTS, Tag.TAG_COMPOUND)) {
            CompoundTag comps = stackTag.getCompound(TAG_COMPONENTS);
            if (comps.contains(COMPONENT_CUSTOM_DATA, Tag.TAG_COMPOUND)) {
                CompoundTag custom = comps.getCompound(COMPONENT_CUSTOM_DATA);
                if (custom.contains(TAG_NODE, Tag.TAG_STRING)) {
                    raw = custom.getString(TAG_NODE);
                }
            }
        }
        if (raw == null && stackTag.contains("tag", Tag.TAG_COMPOUND)) {
            CompoundTag legacyTag = stackTag.getCompound("tag");
            if (legacyTag.contains(TAG_NODE, Tag.TAG_STRING)) {
                raw = legacyTag.getString(TAG_NODE);
            }
        }
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        try {
            return NodeLocation.parseFull(raw);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }
}
