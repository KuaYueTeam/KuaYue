package cn.kycraft.kuayue.spi.signage;

import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.Set;

/**
 * Static capabilities of a {@link SignageHost}: supported signage type IDs and available surfaces.
 */
public record HostDescription(Set<ResourceLocation> supportedTypes, List<SignageSurface> surfaces) {

    public HostDescription {
        supportedTypes = supportedTypes == null ? Set.of() : Set.copyOf(supportedTypes);
        surfaces = surfaces == null ? List.of() : List.copyOf(surfaces);
    }

    public boolean supports(ResourceLocation typeId) {
        return typeId != null && supportedTypes.contains(typeId);
    }
}
