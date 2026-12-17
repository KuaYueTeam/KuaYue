package cn.kycraft.kuayue.parts.locomotives.jy;

import cn.kycraft.kuayue.parts.core.panel.proxy.TrainPanelProxyBlockEntity;
import cn.kycraft.lattice.rendering.models.mc.proxies.ProxyModelInput;
import cn.kycraft.lattice.rendering.models.uml.dynamic.proxy.ProxyComposition;

/** Java-side state and playback policy for the JY maintenance end face. */
final class JYMaintenanceEndFaceProxy {
    private JYMaintenanceEndFaceProxy() {
    }

    static ProxyComposition<TrainPanelProxyBlockEntity, ProxyModelInput, Void, Void, Void> create(
            TrainPanelProxyBlockEntity element
    ) {
        return JYMaintenanceBooleanClipProxy.create(
                element,
                JYMaintenanceEndFaceBlock.OPEN,
                "door_open",
                "endface"
        );
    }
}
