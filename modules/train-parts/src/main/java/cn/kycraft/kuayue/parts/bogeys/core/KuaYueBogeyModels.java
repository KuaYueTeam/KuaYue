package cn.kycraft.kuayue.parts.bogeys.core;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.lattice.create.proxy.BogeyModels;
import cn.kycraft.lattice.rendering.models.mc.api.ModelLightingDefaults;
import cn.kycraft.lattice.rendering.models.mc.proxies.ModelPart;
import cn.kycraft.lattice.rendering.models.uml.backend.ModelLightingMode;
import com.simibubi.create.content.trains.bogey.BogeySizes;
import com.simibubi.create.content.trains.bogey.BogeyStyle;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Registers compiled data-driven bogey model plans and their shared placement entries.
 */
public final class KuaYueBogeyModels {
    private record Key(ResourceLocation style, ResourceLocation size) {
        private Key {
            Objects.requireNonNull(style, "style");
            Objects.requireNonNull(size, "size");
        }
    }

    private static final Map<Key, BogeyModelPlan> PLANS = new ConcurrentHashMap<>();

    private KuaYueBogeyModels() {
    }

    /**
     * Registers one style/size placement and retains its compiled motion plan.
     * KuaYue's diffuse OBJ bogey parts use the same block lightmap as the carriage panels.
     *
     * @param style committed Create style
     * @param size  registered Create size
     * @param plan  compiled data-driven model plan
     */
    public static void register(BogeyStyle style, BogeySizes.BogeySize size, BogeyModelPlan plan) {
        Objects.requireNonNull(style, "style");
        Objects.requireNonNull(size, "size");
        Objects.requireNonNull(plan, "plan");
        List<ModelPart> parts = plan.staticParts();
        registerLightingDefaults(parts);
        BogeyModels.register(style.id, size,
                new BogeyModels.Placement(parts, plan.yOffset(), BogeyHostAlignment.PLACED_YAW));
        PLANS.put(new Key(style.id, size.id()), plan);
    }

    static void registerLightingDefaults(List<ModelPart> parts) {
        for (ModelPart part : parts) {
            ResourceLocation model = part.model();
            if (KuaYue.MODID.equals(model.getNamespace()) && model.getPath().startsWith("models/block/bogey/")
                    && model.getPath().endsWith(".obj")) {
                ModelLightingDefaults.register(model, ModelLightingMode.BLOCK);
            }
        }
    }

    /**
     * Resolves a compiled plan for a style and size pair.
     *
     * @param styleId committed style ID
     * @param sizeId  registered size ID
     * @return the compiled plan, or {@code null} when this pair has no data-driven plan
     */
    public static @Nullable BogeyModelPlan resolve(
            ResourceLocation styleId,
            ResourceLocation sizeId
    ) {
        if (styleId == null || sizeId == null) {
            return null;
        }
        return PLANS.get(new Key(styleId, sizeId));
    }
}
