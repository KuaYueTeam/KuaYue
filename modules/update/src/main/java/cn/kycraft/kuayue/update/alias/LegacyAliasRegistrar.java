package cn.kycraft.kuayue.update.alias;

import cn.kycraft.kuayue.update.alias.LegacyIdMappings.IdMapping;
import cn.kycraft.kuayue.update.alias.LegacyIdMappings.RegistryKind;
import com.mojang.logging.LogUtils;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.slf4j.Logger;

import java.util.List;

/**
 * Registers all KuaYue 1.0 -> 2.0 ID mappings from {@link LegacyIdMappings} using
 * NeoForge's native {@link Registry#addAlias} feature during {@link RegisterEvent}.
 */
public final class LegacyAliasRegistrar {

    private static final Logger LOGGER = LogUtils.getLogger();

    private LegacyAliasRegistrar() {}

    public static void onRegister(RegisterEvent event) {
        if (event.getRegistryKey().equals(Registries.BLOCK)) {
            registerAliases(event.getRegistry(), LegacyIdMappings.mappingsFor(RegistryKind.BLOCK), "block");
        } else if (event.getRegistryKey().equals(Registries.ITEM)) {
            registerAliases(event.getRegistry(), LegacyIdMappings.mappingsFor(RegistryKind.ITEM), "item");
        } else if (event.getRegistryKey().equals(Registries.BLOCK_ENTITY_TYPE)) {
            registerAliases(event.getRegistry(), LegacyIdMappings.mappingsFor(RegistryKind.BLOCK_ENTITY_TYPE), "block_entity_type");
        }
    }

    private static void registerAliases(Registry<?> registry, List<IdMapping> mappings, String label) {
        if (mappings.isEmpty()) {
            return;
        }
        for (IdMapping mapping : mappings) {
            registry.addAlias(mapping.legacyId(), mapping.targetId());
        }
        LOGGER.info("Registered {} KuaYue 1.0 -> 2.0 {} registry aliases.", mappings.size(), label);
    }
}
