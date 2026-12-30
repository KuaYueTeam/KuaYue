package cn.kycraft.kuayue.parts.bogeys.core;

import cn.kycraft.lattice.rendering.models.mc.api.ModelLightingDefaults;
import cn.kycraft.lattice.rendering.models.mc.proxies.ModelPart;
import cn.kycraft.lattice.rendering.models.uml.backend.ModelLightingMode;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class KuaYueBogeyModelsTest {
    @Test
    void appliesBlockLightingToTheFrameAndSharedWheelWithoutOverridingOtherAssets() {
        ResourceLocation frame = ResourceLocation.parse("kuayue:models/block/bogey/cw2/bogey_cw2_temple.obj");
        ResourceLocation wheel = ResourceLocation.parse("kuayue:models/block/bogey/915mm_carriage_general_wheel.obj");
        ResourceLocation external = ResourceLocation.parse("addon:models/block/bogey/frame.obj");
        ResourceLocation unrelated = ResourceLocation.parse("kuayue:models/block/other/frame.obj");
        ResourceLocation locomotive = ResourceLocation.parse("kuayue:models/block/bogey/dfh2/dfh2_wheel.bbmodel");
        ModelLightingMode frameMode = ModelLightingDefaults.resolve(frame);
        ModelLightingMode wheelMode = ModelLightingDefaults.resolve(wheel);
        try {
            KuaYueBogeyModels.registerLightingDefaults(List.of(
                    ModelPart.of(frame), ModelPart.of(wheel), ModelPart.of(wheel),
                    ModelPart.of(external), ModelPart.of(unrelated), ModelPart.of(locomotive)));

            assertEquals(ModelLightingMode.BLOCK, ModelLightingDefaults.resolve(frame));
            assertEquals(ModelLightingMode.BLOCK, ModelLightingDefaults.resolve(wheel));
            assertEquals(ModelLightingMode.PBR, ModelLightingDefaults.resolve(external));
            assertEquals(ModelLightingMode.PBR, ModelLightingDefaults.resolve(unrelated));
            assertEquals(ModelLightingMode.PBR, ModelLightingDefaults.resolve(locomotive));
        } finally {
            ModelLightingDefaults.register(frame, frameMode);
            ModelLightingDefaults.register(wheel, wheelMode);
        }
    }
}
