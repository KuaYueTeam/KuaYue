package cn.kycraft.kuayue.parts.locomotives.jy;

import cn.kycraft.kuayue.parts.core.panel.proxy.PanelBooleanClipProxy;
import cn.kycraft.kuayue.parts.core.panel.proxy.TrainPanelProxyBlockEntity;
import cn.kycraft.lattice.rendering.models.mc.proxies.ProxyModelInput;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.proxy.ProxyComposition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import org.jetbrains.annotations.Nullable;

import java.util.function.Supplier;

/** JY maintenance parts keep their own name; the playback policy itself is shared. */
final class JYMaintenanceBooleanClipProxy {
    private JYMaintenanceBooleanClipProxy() {
    }

    static ProxyComposition<TrainPanelProxyBlockEntity, ProxyModelInput, Void, Void, Void> create(
            TrainPanelProxyBlockEntity element,
            BooleanProperty property,
            String clipName,
            String idPrefix
    ) {
        return PanelBooleanClipProxy.create(element, property, clipName, idPrefix);
    }

    static PanelBooleanClipProxy.PlaybackPolicy playback(
            Supplier<@Nullable ModelInstance> model,
            BooleanProperty property,
            String clipName,
            String idPrefix
    ) {
        return PanelBooleanClipProxy.playback(model, property, clipName, idPrefix);
    }
}
