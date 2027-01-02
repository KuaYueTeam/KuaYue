package cn.kycraft.kuayue.content.tech_tree.net;

import cn.kycraft.kuayue.content.tech_tree.TechTreeSystem;
import cn.kycraft.lattice.core.networking.rpc.RpcApi;
import cn.kycraft.lattice.registration.minecraft.payload.PayloadReg;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TechTreeRpcRegistrationTest {

    @Test
    void registerWiresAllRpcEndpointsIncludingSnapshotPush() throws Exception {
        TechTreeRpc.register(TechTreeSystem.REGISTRY);

        Field requestRegistrationField = RpcApi.class.getDeclaredField("requestRegistration");
        requestRegistrationField.setAccessible(true);

        int rpcEndpointCount = 0;
        for (Field field : TechTreeRpc.class.getDeclaredFields()) {
            if (!Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            if (!RpcApi.class.isAssignableFrom(field.getType())) {
                continue;
            }
            field.setAccessible(true);
            RpcApi<?, ?> endpoint = (RpcApi<?, ?>) field.get(null);
            PayloadReg<?> requestRegistration = (PayloadReg<?>) requestRegistrationField.get(endpoint);
            assertNotNull(requestRegistration, "Missing requestRegistration on " + field.getName());
            assertSame(
                    TechTreeSystem.REGISTRY,
                    requestRegistration.getParentReg(),
                    "RPC endpoint " + field.getName() + " must be registered with TechTreeSystem.REGISTRY"
            );
            rpcEndpointCount++;
        }

        assertTrue(rpcEndpointCount >= 6, "Expected all TechTreeRpc endpoints to be checked");
    }
}
