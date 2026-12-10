package cn.kycraft.kuayue.update.techtree;

import cn.kycraft.kuayue.content.tech_tree.NodeLocation;
import cn.kycraft.kuayue.content.tech_tree.UnlockState;
import cn.kycraft.kuayue.update.DataModelUpgrader;
import cn.kycraft.kuayue.update.legacy.LegacyTechTreePlayerData.LegacyPlayerProgress;
import net.minecraft.resources.ResourceLocation;

/**
 * Upgrades KuaYue 1.0 per-player tech tree progress ({@code tech_tree_data.dat}) into
 * KuaYue 2.0's {@link UnlockState} (persisted via NeoForge {@code kuayue:tech_tree} attachment).
 */
public final class TechTreePlayerDataUpgrader
        implements DataModelUpgrader<LegacyPlayerProgress, UnlockState> {

    public static final String ID = "kuayue:v1_tech_tree_player_data";

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String description() {
        return "Upgrades KuaYue 1.0 tech_tree_data PlayerData into KuaYue 2.0 UnlockState attachment.";
    }

    @Override
    public UnlockState upgrade(LegacyPlayerProgress legacy) {
        UnlockState state = new UnlockState();
        mergeInto(legacy, state);
        return state;
    }

    /**
     * Merges 1.0 unlocked/visible nodes and groups into an existing 2.0 {@link UnlockState}
     * without erasing any progress already earned in 2.0.
     */
    public void mergeInto(LegacyPlayerProgress legacy, UnlockState target) {
        for (String rawNode : legacy.unlockedNodes()) {
            try {
                target.unlocked.add(NodeLocation.parseFull(rawNode));
            } catch (IllegalArgumentException ignored) {
                // Skip malformed legacy node ids rather than failing the whole player migration.
            }
        }
        for (String rawGroup : legacy.unlockedGroups()) {
            ResourceLocation id = ResourceLocation.tryParse(rawGroup);
            if (id != null) {
                target.unlockedGroups.add(id);
            }
        }
        for (String rawGroup : legacy.visibleGroups()) {
            ResourceLocation id = ResourceLocation.tryParse(rawGroup);
            if (id != null) {
                target.visibleGroups.add(id);
            }
        }
        for (String rawNode : legacy.visibleNodes()) {
            try {
                target.visibleNodes.add(NodeLocation.parseFull(rawNode));
            } catch (IllegalArgumentException ignored) {
                // Skip malformed legacy node ids.
            }
        }
    }
}
