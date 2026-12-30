package cn.kycraft.kuayue.mixins.client;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.lattice.rendering.models.mc.java_and_bedrock.data.MCTextureData;
import cn.kycraft.lattice.rendering.models.mc.java_and_bedrock.loader.be.BEGeoLayer;
import cn.kycraft.lattice.rendering.models.uml.loaders.MaterialSetBuilder;
import cn.kycraft.lattice.rendering.models.uml.structure.material.Texture;
import cn.kycraft.lattice.rendering.models.uml.structure.material.data.MaterialAlphaMode;
import cn.kycraft.lattice.rendering.models.uml.structure.material.data.MaterialData;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Lattice's Bedrock geometry loader leaves materials at the opaque default, so transparent
 * texels (common on Kuayue cutout atlases such as the end weight models) render black.
 * Route Kuayue Bedrock textures through the cutout pass so alpha 0 stays transparent.
 */
@Mixin(value = BEGeoLayer.class, remap = false)
abstract class LatticeBedrockAlphaMixin {
    private static final MaterialData CUTOUT = new MaterialData() {
        @Override
        public MaterialAlphaMode alphaMode() {
            return MaterialAlphaMode.MASK;
        }

        @Override
        public float alphaCutoff() {
            return 0.5f;
        }
    };

    @Redirect(method = "process", at = @At(value = "INVOKE",
            target = "Lcn/kycraft/lattice/rendering/models/uml/loaders/MaterialSetBuilder;endMaterial()Lcn/kycraft/lattice/rendering/models/uml/loaders/MaterialSetBuilder;"))
    private MaterialSetBuilder<?> kuayue$cutoutAlpha(MaterialSetBuilder<?> builder) {
        for (Texture texture : builder.getTextures().values()) {
            if (texture.getData() instanceof MCTextureData data
                    && data.getIdentifier() instanceof ResourceLocation id
                    && KuaYue.MODID.equals(id.getNamespace())) {
                builder.setMaterialData(CUTOUT);
                break;
            }
        }
        return builder.endMaterial();
    }
}
