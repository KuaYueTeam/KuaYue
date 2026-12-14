package cn.kycraft.kuayue.update.alias;

import cn.kycraft.kuayue.KuaYue;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Central overview table of all KuaYue 1.0 (NeoKuayue) -> KuaYue 2.0 registry ID changes.
 *
 * <p>Every entry declared here is automatically registered as a NeoForge registry alias by
 * {@link LegacyAliasRegistrar} so existing 1.0 worlds transparently resolve legacy block, item,
 * and block-entity IDs to their 2.0 counterparts.</p>
 */
public final class LegacyIdMappings {

    public enum RegistryKind {
        BLOCK,
        ITEM,
        BLOCK_ENTITY_TYPE
    }

    public record IdMapping(
            RegistryKind kind,
            ResourceLocation legacyId,
            ResourceLocation targetId,
            String notes
    ) {
        public IdMapping {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(legacyId, "legacyId");
            Objects.requireNonNull(targetId, "targetId");
            notes = notes == null ? "" : notes;
        }
    }

    private static ResourceLocation ky(String path) {
        return ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, path);
    }

    /**
     * Authoritative 1.0 -> 2.0 ID mapping table.
     */
    public static final List<IdMapping> ALL_MAPPINGS = List.of(
            // BlockEntityType aliases
            new IdMapping(
                    RegistryKind.BLOCK_ENTITY_TYPE,
                    ky("editable_panel_entity"),
                    ky("editable_panel"),
                    "Editable signage panel host BE (TrainPanelSignageBlockEntity)"
            ),
            new IdMapping(
                    RegistryKind.BLOCK_ENTITY_TYPE,
                    ky("company_train_block_entity"),
                    ky("company_panel"),
                    "Companion multiblock panel BE (CompanyTrainBlockEntity)"
            ),
            new IdMapping(
                    RegistryKind.BLOCK_ENTITY_TYPE,
                    ky("blueprint_table_entity"),
                    ky("blueprint_table"),
                    "Tech-tree blueprint table BE (BlueprintTableBlockEntity)"
            ),

            // Block aliases
            new IdMapping(
                    RegistryKind.BLOCK,
                    ky("company_train_panel"),
                    ky("company_panel_block"),
                    "Companion train panel block"
            ),
            new IdMapping(
                    RegistryKind.BLOCK,
                    ky("company_train_door"),
                    ky("company_panel_door"),
                    "Companion train door block"
            ),
            new IdMapping(
                    RegistryKind.BLOCK,
                    ky("company_sliding_door"),
                    ky("company_panel_sliding_door"),
                    "Companion sliding door block"
            ),
            new IdMapping(
                    RegistryKind.BLOCK,
                    ky("company_floor"),
                    ky("company_panel_floor"),
                    "Companion floor slab block"
            ),
            new IdMapping(
                    RegistryKind.BLOCK,
                    ky("company_carport"),
                    ky("company_panel_carport"),
                    "Companion carport slab block"
            )
    );

    private static final Map<ResourceLocation, ResourceLocation> BLOCK_ENTITY_MAP =
            mappingsFor(RegistryKind.BLOCK_ENTITY_TYPE).stream()
                    .collect(Collectors.toUnmodifiableMap(IdMapping::legacyId, IdMapping::targetId));

    private LegacyIdMappings() {}

    public static List<IdMapping> mappingsFor(RegistryKind kind) {
        return ALL_MAPPINGS.stream()
                .filter(mapping -> mapping.kind() == kind)
                .toList();
    }

    /**
     * Resolves a legacy 1.0 BlockEntityType ID to its 2.0 target ID, or returns the input unchanged.
     */
    public static ResourceLocation resolveBlockEntityId(ResourceLocation id) {
        return BLOCK_ENTITY_MAP.getOrDefault(id, id);
    }
}
