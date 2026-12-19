package cn.kycraft.kuayue.parts.bogeys.core;

import cn.kycraft.lattice.create.proxy.BogeyModels;
import cn.kycraft.lattice.create.proxy.ContraptionBogey;
import cn.kycraft.lattice.create.proxy.ContraptionBogeyProxy;
import cn.kycraft.lattice.rendering.models.mc.proxies.ModelPart;

import java.util.List;

/** Train-mounted twin of {@link KuaYueBogeyProxyComposition}. */
public final class KuaYueContraptionBogeyProxy extends ContraptionBogeyProxy {
    @Override
    protected List<ModelPart> partsFor(
            ContraptionBogey element,
            BogeyModels.Placement placement
    ) {
        BogeyModelPlan plan = KuaYueBogeyModels.resolve(
                element.styleId(),
                element.sizeId()
        );
        return plan == null
                ? placement.parts()
                : plan.bind(element::wheelAngle, true);
    }
}
